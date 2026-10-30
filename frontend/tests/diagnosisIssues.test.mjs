import assert from 'node:assert/strict';
import test from 'node:test';
import { ISSUE_GROUPS, readDiagnosisIssues } from '../src/lib/diagnosisIssues.ts';

const issue = (overrides = {}) => ({ name: '토지 이용', group: 'FIRST', locked: false, ...overrides });
const items = (value) => {
  const result = readDiagnosisIssues(value);
  return result.legacyItems ?? result.groups.flatMap(group => group.items);
};
const first = (value) => items(value)[0];

test('계약이 없는 undefined와 null은 빈 결과로 표시하지 않는다', () => {
  for (const value of [undefined, null]) {
    assert.deepEqual(readDiagnosisIssues(value), { state: 'unavailable', groups: [], invalidCount: 0 });
  }
});

test('배열 아닌 응답은 unavailable이다', () => {
  for (const value of [{ issues: [] }, '[]', 0, false]) assert.equal(readDiagnosisIssues(value).state, 'unavailable');
});

test('빈 배열은 empty이고 결과 누락과 구분된다', () => {
  assert.deepEqual(readDiagnosisIssues([]), { state: 'empty', groups: [], invalidCount: 0 });
});

test('전체 행이 잘못된 응답도 empty로 오인하지 않는다', () => {
  assert.deepEqual(readDiagnosisIssues([null, 3, '이슈']), { state: 'ready', groups: [], invalidCount: 3 });
});

test('객체 아닌 행과 배열 행은 개별 invalid로 센다', () => {
  const result = readDiagnosisIssues([null, undefined, [], '이슈', false, 0, issue()]);
  assert.equal(result.invalidCount, 6);
  assert.equal(result.groups[0].items.length, 1);
});

test('이름 누락·빈 이름·다른 자료형 이름은 표시하지 않는다', () => {
  for (const name of [undefined, null, '', ' \n ', 0, {}, ['이슈']]) {
    const result = readDiagnosisIssues([issue({ name })]);
    assert.equal(result.invalidCount, 1);
    assert.deepEqual(result.groups, []);
  }
});

test('이름 원문과 한글은 보존한다', () => {
  assert.equal(first([issue({ name: '  물 이용 · 수질  ' })]).name, '  물 이용 · 수질  ');
});

test('locked가 누락된 참고 응답은 이름이 있으면 표시한다', () => {
  const result = first([{ name: '토지 이용', group: 'CHECK' }]);
  assert.equal(result.locked, false);
  assert.equal(result.name, '토지 이용');
});

test('locked의 잘못된 자료형은 이름이 있어도 invalid이다', () => {
  for (const locked of ['true', 'false', 0, 1, null, {}]) {
    assert.equal(readDiagnosisIssues([issue({ locked })]).invalidCount, 1);
  }
});

test('잠금 항목은 이름이 없어도 그룹 자리만 유지한다', () => {
  assert.deepEqual(first([{ locked: true, group: 'CHECK' }]), {
    key: 'issue-0', code: null, name: null, locked: true, group: 'CHECK', pressureLevel: null,
    pressureLevelLabel: null, noLocation: null, verification: 'UNKNOWN', evidence: [],
  });
});

test('잠금 응답에 잘못 포함된 이름·근거·신뢰도·위치 세부를 노출하지 않는다', () => {
  const view = first([issue({ locked: true, pressureLevel: 'VH', pressureLevelLabel: '매우 높음',
    noLocation: false, locationNote: '비공개 위치', verification: 'VERIFIED', evidence: ['비공개 근거'] })]);
  assert.equal(view.name, null);
  assert.equal(view.pressureLevel, null);
  assert.equal(view.pressureLevelLabel, null);
  assert.equal(view.noLocation, null);
  assert.equal(Object.hasOwn(view, 'locationNote'), false);
  assert.equal(view.verification, 'UNKNOWN');
  assert.deepEqual(view.evidence, []);
});

test('그룹은 고정된 표시 순서로 묶고 응답 rank로 정렬하지 않는다', () => {
  const response = [...ISSUE_GROUPS].reverse().map((group, rank) => issue({ group, rank }));
  assert.deepEqual(readDiagnosisIssues(response).groups.map(group => group.code), [...ISSUE_GROUPS]);
});

test('같은 그룹 안에서 응답 순서를 보존한다', () => {
  const response = [issue({ name: '먼저', rank: 99, product: 0 }), issue({ name: '나중', rank: 1, product: 999 })];
  assert.deepEqual(items(response).map(item => item.name), ['먼저', '나중']);
});

test('rank와 product로 그룹이나 점수를 추론하지 않는다', () => {
  assert.equal(first([issue({ group: undefined, rank: 1, product: 100 })]).group, 'UNKNOWN');
});

test('모든 그룹이 누락된 과거 응답은 완성본처럼 이름 목록으로 보존한다', () => {
  for (const group of [undefined, null]) {
    const result = readDiagnosisIssues([issue({ group }), issue({ name: '잠금 이름', group, locked: true })]);
    assert.equal(result.state, 'legacy');
    assert.deepEqual(result.groups, []);
    assert.deepEqual(result.legacyItems.map(item => item.name), ['토지 이용']);
  }
});

test('알 수 없는 그룹은 임의의 여섯 번째 그룹을 만들지 않고 손상 항목으로 구분한다', () => {
  for (const group of ['', 'FUTURE', 'first', 1, {}]) {
    const result = readDiagnosisIssues([issue({ group })]);
    assert.equal(result.invalidCount, 1);
    assert.deepEqual(result.groups, []);
  }
});

test('해당 없음은 완성본처럼 표시 그룹·잠금 건수에서 제외한다', () => {
  for (const locked of [false, true]) {
    assert.deepEqual(readDiagnosisIssues([issue({ group: 'NOT_RELEVANT', locked })]),
      { state: 'empty', groups: [], invalidCount: 0 });
  }
  assert.deepEqual(readDiagnosisIssues([issue({ group: 'NOT_RELEVANT' }), issue({ group: 'INCALCULABLE' })])
    .groups.map(group => group.code), ['INCALCULABLE']);
});

test('중복 코드·중복 rank라도 index 기반 key가 충돌하지 않는다', () => {
  const result = items([issue({ code: 'X', rank: 1 }), issue({ code: 'X', rank: 1 })]);
  assert.equal(new Set(result.map(item => item.key)).size, 2);
});

test('잘못된 행을 걸러도 원래 응답 index를 key에 유지한다', () => {
  assert.equal(first([null, issue()]).key, 'issue-1');
});

test('명시된 PREDICTED와 VERIFIED만 신뢰도에 반영한다', () => {
  for (const verification of ['PREDICTED', 'VERIFIED']) {
    assert.equal(first([issue({ verification })]).verification, verification);
  }
});

test('신뢰도 누락·null은 완성본 IssueCard의 기본값 Potential을 적용한다', () => {
  for (const verification of [undefined, null]) {
    assert.equal(first([issue({ verification })]).verification, 'PREDICTED');
  }
});

test('명시됐지만 잘못된 신뢰도는 기본값이나 Verified로 바꾸지 않는다', () => {
  for (const verification of ['', 'Potential', 'verified', true]) {
    assert.equal(first([issue({ verification })]).verification, 'UNKNOWN');
  }
});

test('위치 미반영 true와 위치 반영 false는 별도로 보존한다', () => {
  for (const noLocation of [true, false]) assert.equal(first([issue({ noLocation })]).noLocation, noLocation);
});

test('위치 정보가 없거나 자료형이 틀리면 false로 간주하지 않는다', () => {
  for (const noLocation of [undefined, null, 'false', 0]) assert.equal(first([issue({ noLocation })]).noLocation, null);
});

test('압력 수준·라벨·근거를 보존하고 미사용 locationNote는 표시 모델에서 제외한다', () => {
  const view = first([issue({ pressureLevel: 'ND', pressureLevelLabel: '데이터 없음',
    locationNote: '별도 위치 설명', evidence: ['반경 내 기록'] })]);
  assert.equal(view.pressureLevel, 'ND');
  assert.equal(view.pressureLevelLabel, '데이터 없음');
  assert.deepEqual(view.evidence, ['반경 내 기록']);
  assert.equal(Object.hasOwn(view, 'locationNote'), false);
});

test('선택 문자열의 빈 값과 잘못된 자료형은 null로 정리한다', () => {
  for (const value of [undefined, null, '', ' \n ', 0, {}, []]) {
    const view = first([issue({ pressureLevel: value, pressureLevelLabel: value })]);
    assert.equal(view.pressureLevel, null);
    assert.equal(view.pressureLevelLabel, null);
  }
});

test('근거 배열에서 비어 있지 않은 문자열만 순서대로 수집한다', () => {
  assert.deepEqual(first([issue({ evidence: ['연결된 압력: 물 이용', null, 2, {}, '', '  ', '위치 근거'] })]).evidence,
    ['연결된 압력: 물 이용', '위치 근거']);
});

test('배열이 아닌 근거를 문자열화해 노출하지 않는다', () => {
  for (const evidence of [undefined, null, '근거', { text: '근거' }]) {
    assert.deepEqual(first([issue({ evidence })]).evidence, []);
  }
});

test('혼합 응답에서는 유효한 항목과 무효 항목 수를 함께 보존한다', () => {
  const result = readDiagnosisIssues([issue({ group: 'CHECK' }), {}, { locked: true, group: 'FIRST' }, issue({ group: 'NEW' })]);
  assert.equal(result.invalidCount, 2);
  assert.deepEqual(result.groups.map(group => group.code), ['FIRST', 'CHECK']);
  assert.equal(result.groups.reduce((count, group) => count + group.items.length, 0), 2);
});

test('원본 응답과 근거 배열을 수정하지 않는다', () => {
  const evidence = Object.freeze(['위치 근거']);
  const response = Object.freeze([Object.freeze(issue({ evidence }))]);
  const view = first(response);
  view.evidence.push('화면 전용');
  assert.deepEqual(evidence, ['위치 근거']);
  assert.equal(response[0].name, '토지 이용');
});

test('배열 구멍도 조용히 누락하지 않고 무효 항목으로 센다', () => {
  const response = new Array(2);
  response[1] = issue();
  const result = readDiagnosisIssues(response);
  assert.equal(result.invalidCount, 1);
  assert.equal(result.groups[0].items[0].key, 'issue-1');
});
