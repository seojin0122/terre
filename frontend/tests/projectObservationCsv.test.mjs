// 종 관측 기록 CSV 읽기 규칙(src/lib/observationCsv.ts)의 회귀 검사. 완성본 CsvText · ObservationCsv 와 같은 결과인지 본다.
// 실제 서버(#62) 검사가 아니다. 가짜 API 가 이 규칙으로 판정한다.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { decodeCsv, observedDate, parseObservationCsv, splitCsv } from '../src/lib/observationCsv.ts';

const TODAY = '2026-10-29';
const HEAD = '종명,위도,경도,관측일,메모\n';
const parse = text => parseObservationCsv(text, TODAY);
const okRows = (text, n) => {
  const r = parse(text);
  assert.equal(r.errorCount, 0, JSON.stringify(r.errors.slice(0, 3)));
  assert.equal(r.rows.length, n);
  return r;
};
const onlyError = (text, row, reasonPart) => {
  const r = parse(text);
  assert.equal(r.rows.length, 0);
  assert.ok(r.errorCount >= 1);
  assert.equal(r.errors[0].row, row);
  assert.match(r.errors[0].reason, reasonPart);
  return r;
};

test('리뷰 재현: 따옴표 안 줄바꿈이 있는 25,001행은 상한에 걸리지 않고 25,001행으로 읽는다', () => {
  const csv = HEAD + '수달,34.9,127.5,2024-05-17,"첫줄\n둘째줄"\n'.repeat(25_001);
  okRows(csv, 25_001);
});

test('일반 50,000행은 통과, 50,001행은 50,002번째 줄 한 줄 오류로 거절', () => {
  const line = '수달,34.9,127.5,2024-05-17\n';
  okRows('종명,위도,경도,관측일\n' + line.repeat(50_000), 50_000);
  const r = onlyError('종명,위도,경도,관측일\n' + line.repeat(50_001), 50_002, /50000행까지/);
  assert.equal(r.errorCount, 1);
});

test('따옴표 안 쉼표 · "" · 줄바꿈은 한 칸이고, 나머지 칸 위치가 밀리지 않는다', () => {
  const r = okRows(HEAD + '"수달, 어린 개체",34.9,127.5,2024-05-17,"그가 ""봤다""\n고 함"\n저어새,,,2024-05,\n', 2);
  assert.equal(r.rows[0].speciesName, '수달, 어린 개체');
  assert.deepEqual([r.rows[0].lat, r.rows[0].lng], [34.9, 127.5]);
  assert.equal(r.rows[1].rowNo, 3);
  assert.deepEqual(splitCsv('a,"b\nc",d\n').rows, [['a', 'b\nc', 'd']]);
});

test('빈 줄은 건너뛰고 행 번호는 그대로 센다. CRLF · CR · LF 를 모두 줄 끝으로 본다', () => {
  const r = okRows('종명,위도,경도,관측일\r\n\r\n수달,34.9,127.5,2024-05-17\r\n , , , \r\n삵,,,2024\r\n', 2);
  assert.deepEqual(r.rows.map(x => x.rowNo), [3, 5]);
  okRows('종명,위도,경도,관측일\r수달,34.9,127.5,2024-05-17\r삵,,,2024\r', 2);
  okRows('종명,위도,경도,관측일\n수달,34.9,127.5,2024-05-17', 1); // 마지막 줄 끝 줄바꿈 없음
});

test('EOF 까지 닫히지 않은 따옴표는 따옴표를 연 줄 하나로 거절(아무것도 저장 안 함)', () => {
  const r = onlyError(HEAD + '수달,34.9,127.5,2024-05-17,"닫히지않음\n', 2, /따옴표/);
  assert.equal(r.errorCount, 1);
  onlyError(HEAD + '삵,,,2024,\n수달,34.9,127.5,2024-05-17,"닫히지\n않음\n', 3, /따옴표/);
});

test('UTF-8(BOM 포함) · CP949 로 저장한 한글 CSV 를 읽는다', () => {
  const utf8Bom = new Uint8Array([0xef, 0xbb, 0xbf, ...new TextEncoder().encode('종명,위도,경도,관측일\n수달,34.9,127.5,2024-05-17\n')]);
  okRows(decodeCsv(utf8Bom), 1);
  // '종명,위도,경도,관측일\r\n수달,34.9,127.5,2024-05-17\r\n' 을 CP949 로 저장한 바이트
  const cp949 = new Uint8Array([193, 190, 184, 237, 44, 192, 167, 181, 181, 44, 176, 230, 181, 181, 44, 176, 252, 195, 248, 192, 207, 13, 10,
    188, 246, 180, 222, 44, 51, 52, 46, 57, 44, 49, 50, 55, 46, 53, 44, 50, 48, 50, 52, 45, 48, 53, 45, 49, 55, 13, 10]);
  const r = okRows(decodeCsv(cp949), 1);
  assert.equal(r.rows[0].speciesName, '수달');
});

test('머리줄: 순서 자유 · 다른 칸 무시 · 빠진 칸은 1행 오류', () => {
  const r = okRows('메모,관측일,경도,위도,종명\nx,2024-05-17,127.5,34.9,수달\n', 1);
  assert.deepEqual([r.rows[0].lat, r.rows[0].lng], [34.9, 127.5]);
  onlyError('종명,위도,경도\n수달,34.9,127.5\n', 1, /'관측일'/);
  onlyError('', 1, /빈 파일/);
  onlyError('종명,위도,경도,관측일\n\n', 2, /한 줄도 없/);
});

test('관측일: 구분자 - . / · 한 자리 월 · 일을 받고, 없는 날짜 · 1800년 전 해 · 오늘 뒤는 거절', () => {
  for (const d of ['2024-5-7', '2024/05/17', '2024.05.17', '2024-05', '2024.5', '2024']) okRows(`종명,위도,경도,관측일\n수달,,,${d}\n`, 1);
  assert.deepEqual(observedDate('2024-5-7'), { date: '2024-05-07', precision: 'DAY' });
  assert.deepEqual(observedDate('2024/05'), { date: '2024-05-01', precision: 'MONTH' });
  assert.deepEqual(observedDate('2024'), { date: '2024-01-01', precision: 'YEAR' });
  for (const d of ['2023-02-29', '2024-13', '2024-00-10', '1799', '24-05-17', '2024-05-17T00']) {
    onlyError(`종명,위도,경도,관측일\n수달,,,${d}\n`, 2, /관측일은/);
  }
  okRows('종명,위도,경도,관측일\n수달,,,2024-02-29\n', 1);
  onlyError('종명,위도,경도,관측일\n수달,,,2026-10-30\n', 2, /오늘보다 뒤/);
});

test('좌표: 둘 다 비우면 좌표 없는 행, 하나만 · 숫자 아님 · 국외는 거절', () => {
  const r = okRows('종명,위도,경도,관측일\n수달,,,2024\n', 1);
  assert.deepEqual([r.rows[0].lat, r.rows[0].lng], [null, null]);
  onlyError('종명,위도,경도,관측일\n수달,34.9,,2024\n', 2, /둘 다/);
  onlyError('종명,위도,경도,관측일\n수달,abc,127.5,2024\n', 2, /숫자로/);
  onlyError('종명,위도,경도,관측일\n수달,0x22,127.5,2024\n', 2, /숫자로/);
  onlyError('종명,위도,경도,관측일\n수달,40,127.5,2024\n', 2, /국내 위치/);
  onlyError('종명,위도,경도,관측일\n,34.9,127.5,2024\n', 2, /종명이 비었/);
});

test('틀린 행이 105개면 앞의 100개만 알려 주고 전체 수는 105, 저장할 행은 없다', () => {
  const r = parse('종명,위도,경도,관측일\n' + '수달,,,2024\n'.repeat(3) + ',,,2024\n'.repeat(105));
  assert.equal(r.errorCount, 105);
  assert.equal(r.errors.length, 100);
  assert.equal(r.errors[0].row, 5);
  assert.equal(r.rows.length, 0);
});
