"""공개 지도 HTTP와 check_map_data.sql의 결과를 점검한다. DB나 서비스 설정을 바꾸지 않는다."""

import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import sys
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import urlopen


def varint(data, pos):
    value = 0
    for shift in range(0, 70, 7):
        if pos >= len(data):
            raise ValueError("잘린 MVT")
        byte = data[pos]
        pos += 1
        value |= (byte & 127) << shift
        if byte < 128:
            return value, pos
    raise ValueError("잘못된 MVT 정수")


def fields(data):
    pos = 0
    while pos < len(data):
        tag, pos = varint(data, pos)
        number, wire = tag >> 3, tag & 7
        if not number:
            raise ValueError("잘못된 MVT 필드")
        if wire == 0:
            value, pos = varint(data, pos)
        else:
            if wire == 2:
                size, pos = varint(data, pos)
            elif wire in (1, 5):
                size = 8 if wire == 1 else 4
            else:
                raise ValueError("지원하지 않는 MVT 필드")
            if pos + size > len(data):
                raise ValueError("잘린 MVT 필드")
            value, pos = data[pos:pos + size], pos + size
        yield number, value


def polygon(data):
    commands, pos = [], 0
    while pos < len(data):
        command, pos = varint(data, pos)
        kind, count = command & 7, command >> 3
        if count < 1 or kind not in (1, 2, 7) or (kind == 7 and count != 1):
            raise ValueError("잘못된 MVT 도형 명령")
        commands.append(kind)
        if kind != 7:
            for _ in range(count * 2):
                _, pos = varint(data, pos)
    return all(kind in commands for kind in (1, 2, 7))


def inspect_tile(data, expected_layer, expected_feature=None, allowed_kinds=None):
    """기존 MapTileIntegrationTest처럼 wire 형식의 이름·속성·폴리곤을 확인한다."""
    layers = []
    for number, raw in fields(data):
        if number != 3:
            continue
        layer, features, keys, values = {}, [], [], []
        for field, value in fields(raw):
            if field == 1:
                layer['name'] = value.decode('utf-8')
            elif field == 2:
                features.append(dict(fields(value)))
            elif field == 3:
                keys.append(value.decode('utf-8'))
            elif field == 4:
                item = dict(fields(value))
                if 1 in item:
                    values.append(item[1].decode('utf-8'))
                elif 4 in item or 5 in item:
                    values.append(item.get(4, item.get(5)))
                else:
                    raise ValueError("예상하지 않은 MVT 속성 값")
            elif field in (5, 15):
                layer[field] = value
        expected_keys = ({'id', 'name', 'kind', 'kind_name'} if expected_layer == 'protected'
                         else {'code', 'name', 'full_name'})
        if (layer.get('name') != expected_layer or layer.get(5) != 4096 or layer.get(15) != 2
                or set(keys) != expected_keys or not features
                or any(f.get(3) != 3 or not polygon(f.get(4, b'')) for f in features)):
            raise ValueError("MVT source-layer·속성·도형 계약 불일치")
        identifiers = set()
        for feature in features:
            tags, pos = [], 0
            packed = feature.get(2, b'')
            while pos < len(packed):
                value, pos = varint(packed, pos)
                tags.append(value)
            if len(tags) % 2 or any(tags[i] >= len(keys) or tags[i + 1] >= len(values)
                                     for i in range(0, len(tags), 2)):
                raise ValueError("잘못된 MVT 속성 참조")
            properties = {keys[tags[i]]: values[tags[i + 1]] for i in range(0, len(tags), 2)}
            if set(properties) != expected_keys:
                raise ValueError("MVT 객체의 필수 속성 누락")
            identifiers.add(str(properties['id' if expected_layer == 'protected' else 'code']))
            if allowed_kinds is not None and properties['kind'] not in allowed_kinds:
                raise ValueError("비공개 또는 미등록 보호지역 종류")
        if expected_feature is not None and str(expected_feature) not in identifiers:
            raise ValueError("DB 대표 도형이 타일에 없습니다")
        layers.append({'source_layer': layer['name'], 'features': len(features), 'keys': sorted(keys)})
    if len(layers) != 1:
        raise ValueError("대표 위치의 MVT가 비어 있거나 레이어 수가 다릅니다")
    return layers[0]


def check(base_url, db_report=None):
    report = {'checked_at': datetime.now(timezone.utc).isoformat(), 'base_url': base_url, 'checks': []}

    def record(name, ok, **details):
        report['checks'].append({'name': name, 'ok': bool(ok), **details})

    def get(path, validator):
        details = {}
        try:
            with urlopen(base_url + path, timeout=30) as response:
                body = response.read(10_000_001)
                details = {'status': response.status, 'bytes': len(body)}
                if len(body) > 10_000_000:
                    raise ValueError("응답 크기 초과")
                details.update(validator(response.headers, body))
                record(path, response.status == 200, **details)
        except HTTPError as exc:
            record(path, False, status=exc.code)
        except (URLError, OSError, ValueError, TypeError, KeyError, AttributeError):
            # 예외 원문에는 URL·접속 정보가 들어갈 수 있다.
            record(path, False, **details, error='응답 없음 또는 공개 지도 계약 불일치')

    def web(headers, body):
        if 'text/html' not in headers.get('Content-Type', '') or b'<html' not in body.lower():
            raise ValueError("web HTML 아님")
        return {}

    def registry(headers, body):
        data = json.loads(body)
        layers = data['layers']
        if (headers.get('Cache-Control') != 'no-store' or not data['revision'] or not layers
                or any(not row.get('source') or not row.get('refDate') for row in layers)):
            raise ValueError("빈 레이어 또는 출처·기준일 누락")
        if db_report is not None:
            expected = {k['code'] for k in db_report['protected_kinds'] if k['is_public']}
            if {row['code'] for row in layers} != expected:
                raise ValueError("DB 공개 종류와 API 목록 불일치")
        return {'revision': data['revision'], 'codes': [row['code'] for row in layers]}

    get('/', web)
    get('/api/v1/layers', registry)
    record('server_db_report', db_report is not None)
    if db_report is not None:
        report['database'] = db_report
        by_level = {r['level']: r for r in db_report['regions']}
        for level in ('SGG', 'EMD'):
            row = by_level.get(level, {})
            record('database_' + level, row.get('rows', 0) > 0 and row.get('invalid') == 0)
        record('database_public_view', db_report['public_rows'] > 0
               and db_report['private_rows_in_public_view'] == 0 and db_report['missing_public_rows'] == 0)
        record('database_geometry', all(k['invalid'] == 0 for k in db_report['protected_kinds']))
        versions = {m['version'] for m in db_report['migrations'] if m['success']}
        record('database_migrations', {'3', '4', '9'} <= versions
               and all(m['success'] for m in db_report['migrations']))
        samples = db_report['samples']
    else:
        # 서버 DB를 아직 읽지 못했을 때의 광주 대표 위치. 성공해도 DB 확인 완료를 대신하지 않는다.
        samples = [{'layer': layer, 'z': 10, 'x': 873, 'y': 405} for layer in ('sgg', 'emd', 'protected')]
    record('sample_layers', {'sgg', 'emd', 'protected'} <= {s['layer'] for s in samples})
    for sample in samples:
        layer = sample['layer']
        path = f"/api/v1/tiles/{layer}/{sample['z']}/{sample['x']}/{sample['y']}.mvt"

        def tile(headers, body, layer=layer, sample=sample):
            cache = 'no-store' if layer == 'protected' else 'max-age=3600, public'
            if (headers.get('Content-Type', '').split(';')[0] != 'application/vnd.mapbox-vector-tile'
                    or headers.get('Cache-Control') != cache):
                raise ValueError("타일 HTTP 계약 불일치")
            allowed = ({k['code'] for k in db_report['protected_kinds'] if k['is_public']}
                       if db_report is not None and layer == 'protected' else None)
            return inspect_tile(body, layer, sample.get('feature'), allowed)

        get(path, tile)
    for layer in ('sgg', 'emd', 'protected'):
        def empty(headers, body):
            if body or headers.get('Content-Type', '').split(';')[0] != 'application/vnd.mapbox-vector-tile':
                raise ValueError("원점 해양 타일은 빈 MVT여야 합니다")
            return {}

        get(f'/api/v1/tiles/{layer}/10/0/0.mvt', empty)
    report['ready'] = all(row['ok'] for row in report['checks'])
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-url', required=True)
    parser.add_argument('--db-report', type=Path, help='같은 서버에서 check_map_data.sql로 얻은 JSON')
    parser.add_argument('--output', type=Path, required=True, help='Git 제외 경로에 저장할 결과 JSON')
    args = parser.parse_args()
    url = urlsplit(args.base_url)
    if url.scheme not in ('http', 'https') or not url.hostname or url.username or url.password or url.query or url.fragment:
        parser.error('접속 정보·쿼리가 없는 HTTP(S) 주소를 지정하세요')
    try:
        db = json.loads(args.db_report.read_text(encoding='utf-8-sig')) if args.db_report else None
        report = check(args.base_url.rstrip('/'), db)
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    except (OSError, ValueError, TypeError, KeyError):
        print('점검 실패: DB 보고서 형식 또는 결과 저장 경로를 확인하세요', file=sys.stderr)
        return 1
    print(f"공개 지도 준비 {'완료' if report['ready'] else '미완료'}: "
          f"{sum(row['ok'] for row in report['checks'])}/{len(report['checks'])}개 확인 통과")
    return 0 if report['ready'] else 1


if __name__ == '__main__':
    sys.exit(main())
