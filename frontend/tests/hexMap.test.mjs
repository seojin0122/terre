// 합성 응답·실제 h3-js·순수 요청 게이트 검사. 실제 HTTP/DB, WebGL, React effect 실행은 별도 QA다.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { cellToBoundary, getResolution, isValidCell, polygonToCells } from 'h3-js';
import { circle } from '../src/lib/map/geo.ts';
import { hexCells, hexFeature } from '../src/lib/map/hex.ts';
import { bandNames, distanceStyle, distanceText, hexLegend, HexRequestGate, readHexParams, readHexResult } from '../src/lib/hexView.ts';

const params = () => ({ siteId: 17, lat: 34.94, lng: 127.5, assessmentId: null, resolution: 8,
  speciesGridKm: 6, nearKm: 3, radiusKm: 3, bandsKm: [1, 3, 5], notes: ['거리 기준', '고정 격자 기준'] });
const inside = id => ({ id, distance: 'INSIDE', band: 0, nearM: 0, species: false });
const within = (id, nearM = 10, band = 1) => ({ id, distance: 'WITHIN', band, nearM, species: false });
const beyond = id => ({ id, distance: 'BEYOND', band: 4, nearM: null, species: false });
const noData = id => ({ id, distance: 'NO_DATA', band: null, nearM: null, species: false });
const response = cells => ({ cells, protectedLayer: true, speciesLayer: false, speciesAreas: [], sources: ['합성 보호지역 출처'] });
const validate = (raw, ids = ['a'], p = params()) => readHexResult(raw, ids, p);
const closedSquare = () => [[127.4, 34.9], [127.46, 34.9], [127.46, 34.96], [127.4, 34.96], [127.4, 34.9]];
const deferred = () => {
  let resolve, reject;
  const promise = new Promise((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
};

test('실제 H3 칸은 원래 원의 셀 ID·해상도·경도위도 경계를 그대로 평가 입력으로 만든다', () => {
  const boundary = circle([127.5, 34.94], 3, 72);
  const original = structuredClone(boundary);
  const cells = hexCells(boundary, 8);
  assert.ok(cells.length > 0 && cells.length < 3000);
  assert.deepEqual(cells.map(c => c.id), polygonToCells([boundary], 8, true));
  assert.equal(new Set(cells.map(c => c.id)).size, cells.length);
  for (const c of cells) {
    assert.ok(isValidCell(c.id));
    assert.equal(getResolution(c.id), 8);
    const expected = cellToBoundary(c.id, true);
    if (expected[0][0] === expected.at(-1)[0] && expected[0][1] === expected.at(-1)[1]) expected.pop();
    assert.deepEqual(c.ring, expected);
    assert.notDeepEqual(c.ring[0], c.ring.at(-1));
    assert.ok(c.ring.every(([lng, lat]) => lng > 120 && lng < 140 && lat > 30 && lat < 40));
  }
  assert.deepEqual(boundary, original);
  assert.ok(hexCells(boundary, 7).length < cells.length);
});

test('완성본 기본 설정(해상도9·반경5km)은 예산 방어에서도 정상 H3 경계를 유지한다', () => {
  const ring = circle([127.5, 34.94], 5, 72);
  const expected = polygonToCells([ring], 9, true);
  const cells = hexCells(ring, 9);
  assert.ok(cells.length > 0 && cells.length <= 3000);
  assert.deepEqual(cells.map(c => c.id), expected);
});

test('해상도15·반경3km 또는 큰 반경은 거대 H3 배열을 만들기 전에 설정 오류로 거부한다', () => {
  assert.throws(() => hexCells(circle([127.5, 34.94], 3, 72), 15), /지도 설정/);
  assert.throws(() => hexCells(circle([127.5, 34.94], 500, 72), 9), /지도 설정/);
  for (const resolution of [-1, 16, 8.5, NaN]) assert.throws(() => hexCells(circle([127.5, 34.94], 3, 72), resolution), /지도 설정/);
  assert.throws(() => hexCells([[NaN, 35], [127, 35], [128, 36], [NaN, 35]], 9), /지도 설정/);
});

test('예상 예산을 통과해도 실제0칸과 3000초과 배열은 평가 요청으로 보내지 않는다', () => {
  assert.throws(() => hexCells(circle([127.5, 34.94], 0.0001, 72), 9), /지도 설정/);
  // 이 범위는 생성 전의 보수적 4배 예산 이내지만 실제 칸 수가3000을 넘는다.
  const boundary = circle([127.5, 34.94], 10, 72);
  const expectedCount = polygonToCells([boundary], 9, true).length;
  assert.ok(expectedCount > 3000 && expectedCount < 12000);
  assert.throws(() => hexCells(boundary, 9), /지도 설정/);
});

test('표시용 90% 축소와 폐합은 평가용 H3 원래 ring과 속성을 변경하지 않는다', () => {
  const cell = hexCells(circle([127.5, 34.94], 1, 72), 8)[0];
  const original = structuredClone(cell);
  const props = { color: '#e5484d', h: 1150, tip: '거리 0 m', id: '다른 ID로 바꾸지 않음' };
  const originalProps = structuredClone(props);
  cell.ring.forEach(Object.freeze); Object.freeze(cell.ring); Object.freeze(cell);
  const feature = hexFeature(cell, props);
  const ring = feature.geometry.coordinates[0];
  const center = cell.ring.reduce((sum, p) => [sum[0] + p[0] / cell.ring.length, sum[1] + p[1] / cell.ring.length], [0, 0]);
  assert.equal(feature.type, 'Feature');
  assert.equal(feature.geometry.type, 'Polygon');
  assert.equal(feature.properties.id, cell.id);
  assert.equal(ring.length, cell.ring.length + 1);
  assert.deepEqual(ring[0], ring.at(-1));
  for (let i = 0; i < cell.ring.length; i++) {
    assert.ok(Math.abs(ring[i][0] - (center[0] + (cell.ring[i][0] - center[0]) * 0.9)) < 1e-10);
    assert.ok(Math.abs(ring[i][1] - (center[1] + (cell.ring[i][1] - center[1]) * 0.9)) < 1e-10);
  }
  assert.deepEqual(cell, original);
  assert.deepEqual(props, originalProps);
  assert.deepEqual(hexFeature(cell, {}, 1).geometry.coordinates[0].slice(0, -1), cell.ring);
});

test('정상 설정은 미진단/기존 진단 모두 읽고 입력을 수정하거나 기본값을 덧붙이지 않는다', () => {
  for (const assessmentId of [null, 41]) {
    const p = { ...params(), assessmentId };
    const original = structuredClone(p);
    assert.deepEqual(readHexParams(p, 17), original);
    assert.deepEqual(p, original);
  }
});

test('다른 사업장·잘못된 좌표·해상도·범위·격자·대기록은 설정 오류로 거부한다', () => {
  assert.throws(() => readHexParams({}, 17), /지도 응답/);
  const invalid = [null, undefined, [], { siteId: 18 }, { lat: NaN }, { lng: Infinity }, { lng: 181 }, { lat: -91 },
    { lat: '34.94' }, { resolution: -1 }, { resolution: 16 }, { resolution: 8.5 },
    { radiusKm: 0 }, { radiusKm: -1 }, { radiusKm: Infinity }, { speciesGridKm: 0 }, { speciesGridKm: '6' },
    { nearKm: NaN }, { nearKm: -1 }, { assessmentId: 0 }, { assessmentId: -1 }, { assessmentId: 1.5 },
    { assessmentId: Number.MAX_SAFE_INTEGER + 1 }, { notes: null }, { notes: [null] }];
  for (const patch of invalid) {
    const raw = patch == null || Array.isArray(patch) ? patch : { ...params(), ...patch };
    assert.throws(() => readHexParams(raw, 17), /지도 응답/);
  }
});

test('거리 구간은 비어 있거나 음수·중복·역순·비숫자이면 임의 정렬/기본값 대신 오류다', () => {
  for (const bandsKm of [[], null, [0], [-1, 2], [1, 1], [3, 1], [1, NaN], [1, Infinity], ['1', 3]]) {
    assert.throws(() => readHexParams({ ...params(), bandsKm }, 17), /지도 응답/);
  }
});

test('서버가 정한 안(0)·거리 구간·BEYOND를 순서와 무관하게 ID로 연결하며 원본을 보존한다', () => {
  const raw = response([beyond('c'), within('b', 1010, 2), inside('a')]);
  const original = structuredClone(raw);
  assert.deepEqual(validate(raw, ['a', 'b', 'c']), original);
  assert.deepEqual(raw, original);
  assert.equal(distanceText(params(), raw.cells[2]), '보호지역 안');
  assert.equal(distanceText(params(), raw.cells[1]), '가장 가까운 보호지역 1.0 km');
  assert.equal(distanceText(params(), within('b', 990)), '가장 가까운 보호지역 990 m');
});

test('자료 없음은 안의 거리 0이나 구간 밖과 섞지 않고 별도 회색/문구로 표시한다', () => {
  const data = { ...response([noData('a')]), protectedLayer: false };
  assert.deepEqual(validate(data), data);
  assert.equal(distanceText(params(), inside('a')), '보호지역 안');
  assert.equal(distanceText(params(), beyond('a')), '5 km 안에 보호지역 없음');
  assert.equal(distanceText(params(), noData('a')), '보호지역 자료가 없어 거리를 모름');
  assert.deepEqual(distanceStyle(0, 4), { color: '#e5484d', h: 1150 });
  assert.deepEqual(distanceStyle(4, 4), { color: '#d6e6ff', h: 60 });
  assert.deepEqual(distanceStyle(null, 4), { color: '#b8bec7', h: 20 });
});

test('완성본 거리 색띠와 높이 공식을 유지하고 거리만으로 단조롭게 낮아진다', () => {
  const expectedColors = ['#e5484d', '#ff8a3d', '#ffb347', '#5394f2', '#d6e6ff'];
  let previousHeight = Infinity;
  for (let band = 0; band <= 4; band++) {
    const style = distanceStyle(band, 4);
    assert.equal(style.color, expectedColors[band]);
    assert.equal(style.h, Math.round(60 + 1090 * Math.pow(1 - band / 4, 1.4)));
    assert.ok(style.h < previousHeight);
    previousHeight = style.h;
  }
  assert.deepEqual(bandNames(params()), ['보호지역 안', '1 km 이내', '1~3 km', '3~5 km', '5 km 안에 없음']);
});

test('서버 거리값은 원래 셀 중심의 거리로 표시하고 표시용 축소/반올림에서 상태를 재판정하지 않는다', () => {
  const p = params();
  const raw = response([within('a', 10, 1)]);
  assert.equal(validate(raw).cells[0].band, 1);
  assert.equal(distanceText(p, raw.cells[0]), '가장 가까운 보호지역 10 m');
  // 외부인 칸은 최소 10m로 올려 반환하므로 0m 내부로 다시 해석하지 않는다.
  assert.throws(() => validate(response([within('a', 0, 1)])), /지도 응답/);
  assert.notEqual(distanceStyle(1, 4).h, distanceStyle(0, 4).h);
});

test('응답 미수신·자료형 누락·상태 누락을 정상적인 NO_DATA 결과로 바꾸지 않는다', () => {
  for (const raw of [undefined, null, [], {}, { ...response([inside('a')]), cells: null },
    { ...response([inside('a')]), protectedLayer: undefined }, { ...response([inside('a')]), speciesLayer: 'false' },
    { ...response([inside('a')]), speciesAreas: null }, { ...response([inside('a')]), sources: [null] },
    response([{ ...inside('a'), distance: 'UNKNOWN' }]), response([{ ...inside('a'), species: undefined }])]) {
    assert.throws(() => validate(raw), /지도 응답/);
  }
});

test('누락·중복·다른 요청 ID와 중복 입력 ID는 정상 결과에서 제외하는 대신 응답 전체를 거부한다', () => {
  for (const cells of [[], [inside('a'), inside('b')], [inside('old')],
    [{ ...inside('a'), id: null }], [inside('a'), inside('a')]]) {
    assert.throws(() => validate(response(cells), cells.length === 2 ? ['a', 'c'] : ['a']), /지도 응답/);
  }
  assert.throws(() => validate(response([inside('a'), inside('a')]), ['a', 'a']), /지도 응답/);
});

test('거리 상태와 band·nearM·자료 공개 여부의 모순은 0이나 기본 구간으로 보정하지 않는다', () => {
  const badCells = [{ ...inside('a'), band: 1 }, { ...inside('a'), nearM: null }, { ...inside('a'), nearM: 10 },
    { ...within('a'), band: 0 }, { ...within('a'), band: 4 }, { ...within('a'), band: 1.5 },
    { ...within('a'), nearM: -10 }, { ...within('a'), nearM: NaN }, { ...within('a'), nearM: null },
    { ...beyond('a'), band: null }, { ...beyond('a'), nearM: 6000 },
    { ...noData('a'), band: 0 }, { ...noData('a'), nearM: 0 }];
  for (const cell of badCells) assert.throws(() => validate(response([cell])), /지도 응답/);
  assert.throws(() => validate({ ...response([inside('a')]), protectedLayer: false }), /지도 응답/);
  assert.throws(() => validate(response([noData('a')])), /지도 응답/);
  assert.throws(() => validate(response([{ ...inside('a'), species: true }])), /지도 응답/);
});

test('종 격자는 서버가 반환한 외곽 그대로 사용하고 관측 좌표·개수나 내부 점을 만들어내지 않는다', () => {
  const ring = closedSquare();
  const raw = { ...response([{ ...inside('a'), species: true }]), speciesLayer: true, speciesAreas: [ring] };
  const original = structuredClone(raw);
  const accepted = validate(raw);
  assert.deepEqual(accepted, original);
  assert.deepEqual(accepted.speciesAreas[0], ring);
  assert.deepEqual(raw, original);
  assert.equal(accepted.cells[0].species, true);
  assert.throws(() => validate({ ...raw, speciesLayer: false }), /지도 응답/);
});

test('종 고정 격자의 분절된 외곽(5점 초과)은 허용한다', () => {
  const ring = [[127.4, 34.9], [127.43, 34.9], [127.46, 34.9], [127.46, 34.93], [127.46, 34.96],
    [127.43, 34.96], [127.4, 34.96], [127.4, 34.93], [127.4, 34.9]];
  const raw = { ...response([inside('a')]), speciesLayer: true, speciesAreas: [ring] };
  assert.deepEqual(validate(raw).speciesAreas[0], ring);
  const clockwise = [...ring].reverse();
  assert.deepEqual(validate({ ...raw, speciesAreas: [clockwise] }).speciesAreas[0], clockwise);
});

test('종 고정 격자의 미폐합·잘못된 좌표·삼각형·퇴화·자기교차 링은 거부한다', () => {
  const badRings = [[], [[127, 35]], closedSquare().slice(0, -1),
    [[127, 35], [127.1, 35], [127, 35.1], [127, 35]],
    [[127, 35], [127, 35], [127, 35], [127, 35], [127, 35]],
    [[127, 35], [127.1, 35], [127.2, 35], [127.3, 35], [127, 35]],
    [[127, 35], [127.1, 35.1], [127.1, 35], [127, 35.1], [127, 35]],
    // 부호 면적이 0이 아닌 자기교차: 면적 검사만으로 통과시키지 않는다.
    [[127, 35], [127.2, 35.2], [127, 35.2], [127.2, 35], [127.3, 35.1], [127, 35]],
    [[127, 35], [181, 35], [127.1, 35.1], [127, 35.1], [127, 35]],
    [[127, 35], [127.1, NaN], [127.1, 35.1], [127, 35.1], [127, 35]],
    [[127, 35], [127.1, 35], [127.1, 91], [127, 35.1], [127, 35]]];
  for (const ring of badRings) {
    assert.throws(() => validate({ ...response([inside('a')]), speciesLayer: true, speciesAreas: [ring] }), /지도 응답/);
  }
});

test('범례는 거리 전 구간과 자료 없음·고정 격자를 구분하며 정확한 관측 위치로 표현하지 않는다', () => {
  const raw = { ...response([noData('a')]), protectedLayer: false, speciesLayer: true, speciesAreas: [closedSquare()] };
  const legend = hexLegend(params(), validate(raw));
  assert.equal(legend.title, '색과 높이 = 보호지역까지 거리');
  assert.equal(legend.rows.length, 7);
  assert.deepEqual(legend.rows[5], { label: '자료 없음', color: '#b8bec7' });
  assert.equal(legend.rows[6].dashed, true);
  assert.match(legend.rows[6].label, /6 km.*정확한 위치 아님/);
  assert.equal(hexLegend(params(), validate(response([inside('a')]))).rows.length, 5);
});

test('계산 취소 뒤 늦게 성공한 응답은 지도·범례·UI에 반영되지 않는다', async () => {
  const gate = new HexRequestGate();
  const delayed = deferred(), applied = [];
  const version = gate.next();
  const pending = delayed.promise.then(value => { if (gate.accepts(version)) applied.push(value); });
  gate.invalidate();
  delayed.resolve('취소된 결과');
  await pending;
  assert.deepEqual(applied, []);
  assert.equal(gate.accepts(version), false);
});

test('사업장 전환/재시도 후 이전 성공과 실패는 무시하고 최신 응답만 반영한다', async () => {
  const gate = new HexRequestGate(), applied = [], errors = [];
  const first = deferred(), second = deferred();
  const firstVersion = gate.next();
  const pendingFirst = first.promise.then(value => { if (gate.accepts(firstVersion)) applied.push(value); })
    .catch(error => { if (gate.accepts(firstVersion)) errors.push(error.message); });
  const secondVersion = gate.next();
  const pendingSecond = second.promise.then(value => { if (gate.accepts(secondVersion)) applied.push(value); });
  second.resolve('현재 사업장');
  await pendingSecond;
  first.reject(new Error('이전 사업장 실패'));
  await pendingFirst;
  assert.deepEqual(applied, ['현재 사업장']);
  assert.deepEqual(errors, []);
  const oldSuccess = gate.next();
  const latest = gate.next();
  assert.equal(gate.accepts(oldSuccess), false);
  assert.equal(gate.accepts(latest), true);
});

test('화면 정리 invalidate는 아직 도착하지 않은 설정과 계산을 모두 막고 다음 요청은 다시 허용한다', async () => {
  const gate = new HexRequestGate(), delayed = deferred(), applied = [];
  const version = gate.next();
  const pending = delayed.promise.then(value => { if (gate.accepts(version)) applied.push(readHexParams(value, 17)); });
  gate.invalidate();
  delayed.resolve(params());
  await pending;
  assert.deepEqual(applied, []);
  const retry = gate.next();
  assert.ok(gate.accepts(retry));
  gate.invalidate();
  assert.ok(!gate.accepts(retry));
});
