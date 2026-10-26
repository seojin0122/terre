import importlib.util
import json
from pathlib import Path

import pytest


@pytest.fixture
def checker():
    path = Path(__file__).resolve().parents[1] / 'check_map_deployment.py'
    spec = importlib.util.spec_from_file_location('check_map_deployment', path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def integer(value):
    result = bytearray()
    while value > 127:
        result.append((value & 127) | 128)
        value >>= 7
    return bytes(result) + bytes([value])


def field(number, value):
    if isinstance(value, int):
        return integer(number << 3) + integer(value)
    return integer((number << 3) | 2) + integer(len(value)) + value


def tile(layer, *, geometry=True):
    keys = ['id', 'name', 'kind', 'kind_name'] if layer == 'protected' else ['code', 'name', 'full_name']
    commands = bytes([9, 0, 0, 18, 20, 0, 0, 20, 15]) if geometry else b''
    feature = field(2, bytes(v for i in range(len(keys)) for v in (i, i))) + field(3, 3) + field(4, commands)
    data = field(1, layer.encode()) + field(2, feature)
    for key in keys:
        data += field(3, key.encode())
    for key in keys:
        value = 'NATIONAL_PARK' if key == 'kind' else key
        data += field(4, field(1, value.encode()))
    return field(3, data + field(5, 4096) + field(15, 2))


@pytest.mark.parametrize('layer', ['sgg', 'emd', 'protected'])
def test_decodes_source_layer_properties_and_polygon(checker, layer):
    result = checker.inspect_tile(tile(layer), layer)
    assert result['source_layer'] == layer
    assert result['features'] == 1
    assert 'name' in result['keys']


@pytest.mark.parametrize('data', [b'', b'not mvt', b'\x1a\x80', tile('emd'), tile('sgg', geometry=False)])
def test_rejects_empty_corrupt_wrong_layer_or_missing_geometry(checker, data):
    with pytest.raises(ValueError):
        checker.inspect_tile(data, 'sgg')


def test_database_feature_and_public_kind_are_verified(checker):
    assert checker.inspect_tile(tile('sgg'), 'sgg', 'code')['features'] == 1
    with pytest.raises(ValueError, match='대표 도형'):
        checker.inspect_tile(tile('sgg'), 'sgg', 'not-in-tile')
    with pytest.raises(ValueError, match='비공개'):
        checker.inspect_tile(tile('protected'), 'protected', allowed_kinds={'OTHER_PUBLIC'})


def database():
    return {'migrations': [{'version': str(v), 'success': True} for v in (3, 4, 9)],
            'regions': [{'level': level, 'rows': 1, 'invalid': 0} for level in ('SGG', 'EMD')],
            'protected_kinds': [{'code': 'NATIONAL_PARK', 'is_public': True, 'rows': 1, 'invalid': 0},
                                {'code': 'PRIVATE', 'is_public': False, 'rows': 1, 'invalid': 0}],
            'public_rows': 1, 'private_rows_in_public_view': 0, 'missing_public_rows': 0,
            'samples': [{'layer': layer, 'z': 12, 'x': 3500, 'y': 1600}
                        for layer in ('sgg', 'emd', 'protected')]}


class Response:
    status = 200

    def __init__(self, body, content_type, cache=None):
        self.body = body
        self.headers = {'Content-Type': content_type, 'Cache-Control': cache}

    def read(self, size):
        return self.body[:size]

    def __enter__(self):
        return self

    def __exit__(self, *args):
        pass


def responses(monkeypatch, checker, *, empty_tiles=False, private_layer=False):
    requested = []

    def get(url, timeout):
        requested.append(url)
        if url.endswith('/layers'):
            layers = [{'code': 'NATIONAL_PARK', 'source': '공개 출처', 'refDate': '2026-10-26'}]
            if private_layer:
                layers.append({'code': 'PRIVATE', 'source': '출처', 'refDate': '2026-10-26'})
            return Response(json.dumps({'revision': 'fixture', 'layers': layers}).encode(),
                            'application/json', 'no-store')
        if url.endswith('.mvt'):
            layer = url.split('/tiles/')[1].split('/')[0]
            body = b'' if empty_tiles or '/10/0/0.mvt' in url else tile(layer)
            cache = 'no-store' if layer == 'protected' else 'max-age=3600, public'
            return Response(body, 'application/vnd.mapbox-vector-tile', cache)
        return Response(b'<html>fixture</html>', 'text/html')

    monkeypatch.setattr(checker, 'urlopen', get)
    return requested


def test_prepared_database_and_actual_polygon_responses_pass(checker, monkeypatch):
    requests = responses(monkeypatch, checker)
    report = checker.check('https://example.test', database())
    assert report['ready']
    assert len(requests) == 8
    assert all(row['ok'] for row in report['checks'])


def test_empty_200_is_not_ready(checker, monkeypatch):
    responses(monkeypatch, checker, empty_tiles=True)
    report = checker.check('https://example.test', database())
    assert not report['ready']
    failed = [r for r in report['checks'] if not r['ok']]
    assert len(failed) == 3
    assert all(r['status'] == 200 and r['bytes'] == 0 for r in failed)


def test_http_success_without_server_database_evidence_is_incomplete(checker, monkeypatch):
    responses(monkeypatch, checker)
    report = checker.check('https://example.test')
    assert not report['ready']
    assert [r['name'] for r in report['checks'] if not r['ok']] == ['server_db_report']


def test_private_layer_is_rejected(checker, monkeypatch):
    responses(monkeypatch, checker, private_layer=True)
    report = checker.check('https://example.test', database())
    assert not report['ready']
    assert not next(r['ok'] for r in report['checks'] if r['name'] == '/api/v1/layers')


@pytest.mark.parametrize('fault', ['region', 'public_view', 'missing_public', 'geometry', 'migration', 'sample'])
def test_database_incompleteness_is_not_ready(checker, monkeypatch, fault):
    responses(monkeypatch, checker)
    db = database()
    if fault == 'region':
        db['regions'][0]['rows'] = 0
    elif fault == 'public_view':
        db['private_rows_in_public_view'] = 1
    elif fault == 'missing_public':
        db['missing_public_rows'] = 1
    elif fault == 'geometry':
        db['protected_kinds'][0]['invalid'] = 1
    elif fault == 'migration':
        db['migrations'][0]['success'] = False
    else:
        db['samples'].pop()
    assert not checker.check('https://example.test', db)['ready']


def test_sql_reads_current_public_data_and_excludes_private_rows(db, loader, raw_dir, monkeypatch, checker):
    loader.load_regions(db, raw_dir)
    monkeypatch.setattr(loader, '_vworld_features', lambda *args, **kwargs: [{
        'type': 'Feature', 'id': 'fixture-park', 'properties': {'park_name': '시험산'},
        'geometry': {'type': 'Polygon', 'coordinates': [[[127, 35], [127.01, 35],
            [127.01, 35.01], [127, 35.01], [127, 35]]]}}])
    loader.load_vworld(db, 'fixture-key', kinds={'NATIONAL_PARK'})
    db.execute("INSERT INTO protected_kind (code,name,sort,sensitive_area,color,default_on,is_public) "
               "VALUES ('PRIVATE','비공개 시험',99,true,'#000000',false,false)")
    db.execute("INSERT INTO protected_area(name,kind,geom,source) "
               "SELECT '비공개 시험','PRIVATE',geom,'합성 입력' FROM protected_area LIMIT 1")
    db.execute('CREATE TABLE flyway_schema_history (installed_rank int, version text, success boolean)')
    db.execute("INSERT INTO flyway_schema_history VALUES (3,'3',true),(4,'4',true),(9,'9',true)")
    db.commit()
    script = (Path(__file__).resolve().parents[1] / 'check_map_data.sql').read_text(encoding='utf-8')
    cursor = db.execute(script)
    results = []
    while True:
        if cursor.description:
            results.extend(cursor.fetchall())
        if not cursor.nextset():
            break
    report = results[0][0]
    assert report['public_rows'] == 1
    assert report['private_rows_in_public_view'] == 0
    assert report['missing_public_rows'] == 0
    assert {r['level'] for r in report['regions']} == {'SIDO', 'SGG', 'EMD'}
    assert {s['layer'] for s in report['samples']} == {'sgg', 'emd', 'protected'}
    assert len(report['protected_kinds']) == 2
    assert all(0 <= s['x'] < 4096 and 0 <= s['y'] < 4096 for s in report['samples'])
    for sample in report['samples']:
        if sample['layer'] == 'protected':
            source = ('SELECT p.id,p.name,p.kind,k.name AS kind_name,p.geom FROM active_protected_area p '
                      'JOIN protected_kind k ON k.code=p.kind')
            columns = 'id,name,kind,kind_name'
        else:
            source = "SELECT code,name,full_name,geom FROM admin_region WHERE level IN ('SGG','EMD')"
            columns = 'code,name,full_name'
        mvt = db.execute(f'''WITH b AS (SELECT ST_TileEnvelope(%s,%s,%s) AS geom), s AS ({source}),
            m AS (SELECT {columns}, ST_AsMVTGeom(ST_Transform(s.geom,3857),b.geom,4096,64,true) AS geom
                  FROM s,b WHERE s.geom && ST_Transform(b.geom,4326))
            SELECT ST_AsMVT(m.*,%s,4096,'geom') FROM m WHERE geom IS NOT NULL''',
            (sample['z'], sample['x'], sample['y'], sample['layer'])).fetchone()[0]
        decoded = checker.inspect_tile(bytes(mvt), sample['layer'], sample['feature'],
                                       {'NATIONAL_PARK'} if sample['layer'] == 'protected' else None)
        assert decoded['features'] > 0
