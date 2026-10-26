import assert from 'node:assert/strict';
import test from 'node:test';
import { cancelScaleChange, changeScaleUnit, createScaleDraft, deleteLegacyScale, editScale, replaceLegacyScale, scaleSquareMetres, scaleStorage } from '../src/lib/activityScale.ts';

const fresh = (text, unit = 'm2') => editScale(changeScaleUnit(createScaleDraft(null), unit), text);

test('빈 값과 숫자 0은 서로 다른 저장값이다', () => {
  assert.equal(scaleStorage(fresh('  ')), null);
  assert.equal(scaleStorage(fresh('0')), '0 ㎡');
  assert.equal(scaleStorage(fresh('0.0000', 'pyeong')), '0 ㎡');
  assert.equal(scaleStorage(editScale(createScaleDraft('2 ㎡'), '')), null);
  for (const blank of [null, '', '   ']) assert.equal(scaleStorage(createScaleDraft(blank)), blank);
});

test('평은 정확히 3.3058을 곱하고 숫자가 아닌 문자열 계약으로 저장한다', () => {
  for (const [value, expected] of [['1', '3.3058 ㎡'], ['10', '33.058 ㎡'], ['0.1', '0.3306 ㎡'], ['1.25', '4.1323 ㎡']]) {
    assert.equal(scaleStorage(fresh(value, 'pyeong')), expected);
  }
});

test('소수 넷째 자리 반올림과 선행/후행 0 정리', () => {
  for (const [value, expected] of [['001.23000', '1.23 ㎡'], ['.5', '0.5 ㎡'], ['1.', '1 ㎡'], ['1.23444', '1.2344 ㎡'], ['1.23445', '1.2345 ㎡'], ['0.00005', '0.0001 ㎡']]) {
    assert.equal(scaleStorage(fresh(value)), expected);
  }
});

test('음수·비숫자·지수·쉼표·무한값·불완전한 소수는 저장하지 않는다', () => {
  for (const value of ['-1', '-0', 'NaN', 'Infinity', '1e3', '1,000', '1 2', '1㎡', '.', '+1', '0x10']) {
    const draft = fresh(value);
    assert.equal(draft.error, 'number', value);
    assert.throws(() => scaleStorage(draft), /Invalid activity scale/);
    assert.deepEqual(changeScaleUnit(draft, 'pyeong'), draft, '잘못된 입력을 전환하면서 지우지 않는다');
  }
});

test('아주 작은 양수를 0으로, 긴 값을 Infinity로 바꾸지 않는다', () => {
  assert.equal(fresh('0.00001').error, 'tooSmall');
  assert.equal(fresh('0.000001', 'pyeong').error, 'tooSmall');
  assert.equal(fresh('9'.repeat(200)).error, 'tooLong');
  assert.equal(fresh('9'.repeat(201)).error, 'tooLong');
  const large = '12345678901234567890.1234';
  assert.equal(scaleStorage(fresh(large)), `${large} ㎡`);
});

test('단위 왕복 1000회에도 값이 바뀌거나 재환산되지 않는다', () => {
  for (const input of ['0', '1', '33.058', '0.0001', '12345678901234567890.1234']) {
    let draft = fresh(input);
    const stored = scaleStorage(draft);
    for (let i = 0; i < 1000; i++) {
      draft = changeScaleUnit(changeScaleUnit(draft, 'pyeong'), 'm2');
    }
    assert.equal(scaleStorage(draft), stored);
    assert.equal(scaleSquareMetres(draft), input);
  }
});

test('재조회·동일 값 재입력·반복 저장은 기존 문자열을 그대로 유지한다', () => {
  for (const original of ['00100.0000 ㎡', ' 100 m² ', '100m2', '10 평', '0 ㎡']) {
    let draft = createScaleDraft(original);
    assert.equal(draft.legacy, false);
    for (let i = 0; i < 10; i++) {
      draft = changeScaleUnit(draft, 'pyeong');
      draft = editScale(draft, draft.text); // 표시된 평 숫자를 다시 입력해도 같은 ㎡ 정밀도
      assert.equal(scaleStorage(draft), original);
      draft = createScaleDraft(scaleStorage(draft));
    }
  }
});

test('새 값은 저장하고 재조회해도 ㎡로 일관되게 표시한다', () => {
  const saved = scaleStorage(fresh('10', 'pyeong'));
  const reloaded = createScaleDraft(saved);
  assert.equal(reloaded.text, '33.058');
  assert.equal(reloaded.unit, 'm2');
  assert.equal(scaleStorage(reloaded), saved);
  assert.equal(scaleStorage(editScale(reloaded, '34')), '34 ㎡');
});

test('단위 없는 숫자·생산량·해석 불가 문자열을 원문 그대로 보존한다', () => {
  for (const original of ['100', '0', '-1 ㎡', '연산 120만 톤', '약 20평', '1,000㎡', '0.00001㎡']) {
    const draft = createScaleDraft(original);
    assert.equal(draft.legacy, true, original);
    assert.equal(draft.text, '');
    assert.equal(scaleStorage(draft), original);
    assert.equal(scaleStorage(changeScaleUnit(draft, 'pyeong')), original);
  }
});

test('기존 기록 교체는 명시적 동작과 유효한 숫자가 모두 필요하다', () => {
  const original = '연산 120만 톤';
  const replacing = replaceLegacyScale(createScaleDraft(original));
  assert.equal(replacing.error, 'replacementRequired');
  assert.throws(() => scaleStorage(replacing));
  assert.throws(() => scaleStorage(editScale(replacing, '')));
  assert.equal(scaleStorage(editScale(replacing, '0')), '0 ㎡');
  assert.equal(scaleStorage(editScale(replacing, '100')), '100 ㎡');
  assert.equal(scaleStorage(editScale(changeScaleUnit(replacing, 'pyeong'), '10')), '33.058 ㎡');
  assert.equal(scaleStorage(createScaleDraft(replacing.original)), original);
});

test('기존 고정밀 면적은 읽기에서 반올림하지 않고 명시 교체를 요구한다', () => {
  const draft = createScaleDraft('1.000049 ㎡');
  assert.equal(draft.legacy, true);
  assert.equal(scaleStorage(draft), '1.000049 ㎡');
  assert.equal(scaleStorage(editScale(replaceLegacyScale(draft), '1')), '1 ㎡');
  assert.equal(createScaleDraft('1.0000000 ㎡').legacy, false);
});

test('기존 기록 명시 삭제만 null을 만들고 취소는 공백까지 원문을 복원한다', () => {
  for (const original of ['  연산 120만 톤  ', '0', '100', '1.000049 ㎡']) {
    const kept = createScaleDraft(original);
    const pending = deleteLegacyScale(kept);
    assert.equal(kept.deleting, false, '원래 상태를 직접 변경하지 않는다');
    assert.equal(pending.original, original);
    assert.equal(pending.deleting, true);
    assert.equal(pending.replacing, false);
    assert.equal(pending.error, null);
    assert.equal(scaleStorage(pending), null);
    assert.deepEqual(changeScaleUnit(pending, 'pyeong'), pending);
    assert.deepEqual(editScale(pending, '0'), pending, '삭제 예약과 숫자 교체는 구분한다');
    assert.deepEqual(cancelScaleChange(pending), kept);
    assert.equal(scaleStorage(cancelScaleChange(pending)), original);
    const reloaded = createScaleDraft(scaleStorage(pending));
    assert.equal(reloaded.legacy, false);
    assert.equal(reloaded.text, '');
    assert.equal(scaleStorage(reloaded), null);
  }
});

test('숫자 교체 중 삭제를 선택해도 취소하면 원문, 명시적 0 교체는 숫자 0이다', () => {
  const original = ' 연산 120만 톤 ';
  const replacing = replaceLegacyScale(createScaleDraft(original));
  assert.throws(() => scaleStorage(editScale(replacing, '')));
  const deleting = deleteLegacyScale(editScale(replacing, '50'));
  assert.equal(scaleStorage(deleting), null);
  assert.equal(scaleStorage(cancelScaleChange(deleting)), original);
  const zero = editScale(replaceLegacyScale(cancelScaleChange(deleting)), '0');
  assert.equal(scaleStorage(zero), '0 ㎡');
  assert.equal(zero.deleting, false);
});
