// 원본·서버와 동일한 단계 구분 및 기업 전체의 사업장별 근거 표시를 확인한다.
// 이 단위검사는 실제 회사 자료 HTTP·브라우저 검증을 대신하지 않는다.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { includesLeapStage, leapEvidenceRows } from '../src/lib/reportLeap.ts';

test('복수 LEAP 단계는 E와 A 양쪽에 포함되고 같은 단계가 중복되어도 한 번만 포함된다', () => {
  for (const text of ['E·A', 'E,A', ' E  A ', 'E·A·A', 'E, A']) {
    assert.equal(includesLeapStage(text, 'E'), true);
    assert.equal(includesLeapStage(text, 'A'), true);
    assert.equal(includesLeapStage(text, 'L'), false);
    assert.equal(includesLeapStage(text, 'P'), false);
  }
});

test('단계 없음과 비표준 문자열을 정상 단계로 오인하지 않는다', () => {
  for (const text of [null, undefined, '', ' ', 'NO', 'UNKNOWN', 'EA', 'E/A', 'ASSESS']) {
    for (const stage of ['L', 'E', 'A', 'P']) assert.equal(includesLeapStage(text, stage), false);
  }
  assert.equal(includesLeapStage('E·UNKNOWN', 'UNKNOWN'), false);
});

test('기업 전체의 met 항목은 사업장별 근거를 이름과 함께 보이고 대표를 새로 만들지 않는다', () => {
  const a = { valueText: '확인된 위치 근거', valueNum: null, unit: null };
  const b = { valueText: null, valueNum: 0, unit: 'ha' };
  const item = { name: '사업장 위치', status: 'met', evidence: null, sites: [
    { siteId: 1, siteName: '첫 사업장', status: 'met', evidence: a },
    { siteId: 2, siteName: '둘째 사업장', status: 'met', evidence: b },
  ] };
  const before = structuredClone(item);
  assert.deepEqual(leapEvidenceRows([item]), [
    { name: '사업장 위치 (첫 사업장)', evidence: a },
    { name: '사업장 위치 (둘째 사업장)', evidence: b },
  ]);
  assert.deepEqual(item, before);
});

test('미충족·설명완료 항목의 일부 사업장 근거를 기업 전체 충족 값으로 표시하지 않는다', () => {
  const evidence = { valueText: '일부 사업장에만 있음' };
  for (const status of ['unmet', 'explained']) {
    assert.deepEqual(leapEvidenceRows([{ name: '위치', status, evidence: null,
      sites: [{ siteId: 1, siteName: '사업장', status: 'met', evidence }] }]), []);
  }
  assert.deepEqual(leapEvidenceRows([{ name: '위치', status: 'met', evidence: null,
    sites: [{ siteId: 1, siteName: '사업장', status: 'unmet', evidence }] }]), []);
});

test('서버가 준 기업 공통 근거는 중복해서 펼치지 않고 원래 이름을 유지한다', () => {
  const evidence = { valueText: '공통 정책' };
  assert.deepEqual(leapEvidenceRows([{ name: '정책', status: 'met', evidence,
    sites: [{ siteId: 1, siteName: '사업장', status: 'met', evidence }] }]), [{ name: '정책', evidence }]);
});
