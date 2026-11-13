// 화면 상태 유지 정책(고객사 · 사업장 유지, 화면별 지도 위치, 로그아웃 초기화, 저장하지 않은 입력)과
// 검토 지적(액션 → 진단 고객사, 설정 INVALID 안내)의 순수 규칙을 실제 모듈로 검사한다. 브라우저 화면 검사는 아니다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import {
  cameraKey, clearViewState, loadCamera, rememberWorkContext, saveCamera, workContextParams,
} from '../src/renewal/lib/viewState.ts';
import { discardUnsavedChanges, hasUnsavedChanges, markUnsaved } from '../src/renewal/lib/unsaved.ts';
import { settingsSaveState } from '../src/renewal/lib/settingsState.ts';

const cam = (zoom, siteId) => ({ center: [127.5, 36.2], zoom, pitch: 0, bearing: 0, siteId });

test('지도 메뉴와 진단 화면의 위치는 서로 덮어쓰지 않고, 계정 · 조회 고객사마다 따로 기억한다', () => {
  clearViewState();
  saveCamera(7, '2', 'map', cam(8));
  saveCamera(7, '2', 'diagnosis', cam(12, 21));
  assert.equal(loadCamera(7, '2', 'map').zoom, 8);
  assert.equal(loadCamera(7, '2', 'diagnosis').zoom, 12);
  assert.equal(loadCamera(7, '2', 'diagnosis').siteId, 21, '진단 위치는 보던 사업장과 함께 둔다');
  assert.equal(loadCamera(7, '3', 'map'), null, '다른 고객사의 지도 위치를 쓰지 않는다');
  assert.equal(loadCamera(8, '2', 'map'), null, '다른 계정의 지도 위치를 쓰지 않는다');
  assert.notEqual(cameraKey(7, null, 'map'), cameraKey(7, '2', 'map'));
  saveCamera(7, '2', 'map', { center: [Number.NaN, 1], zoom: 9, pitch: 0, bearing: 0 });
  assert.equal(loadCamera(7, '2', 'map').zoom, 8, '잘못된 값은 저장하지 않는다');
});

test('작업 화면의 고객사 · 사업장을 기억해 운영 관리 · 홈에서 메뉴로 옮길 때 이어 준다(실제 왕복 순서)', () => {
  clearViewState();
  // 고객 업무: 고객사 2 · 사업장 21 지도
  rememberWorkContext(7, 'ADMIN', '/map', new URLSearchParams('org=2&site=21'));
  // 운영 관리로 이동: 주소에 문맥이 없고, 운영 화면은 기억을 건드리지 않는다
  rememberWorkContext(7, 'ADMIN', '/admin/users', new URLSearchParams(''));
  const back = workContextParams(7, new URLSearchParams(''));
  assert.equal(back.get('org'), '2'); assert.equal(back.get('site'), '21');
  // 주소에 이미 문맥이 있으면 그것을 쓴다
  assert.equal(workContextParams(7, new URLSearchParams('org=5')).get('org'), '5');
  assert.equal(workContextParams(7, new URLSearchParams('org=5')).has('site'), false);
  // 다른 계정에는 이어지지 않는다
  assert.equal(workContextParams(9, new URLSearchParams('')).has('org'), false);
});

test('고객사를 바꾸면 이전 고객사의 사업장을 잇지 않고, 목록에서 전체 고객사를 고르면 기억을 지운다', () => {
  clearViewState();
  rememberWorkContext(7, 'ADMIN', '/diagnosis', new URLSearchParams('org=2&site=21'));
  // 고객사 바꾸기(사업장 · 진단 선택이 지워진 주소)
  rememberWorkContext(7, 'ADMIN', '/map', new URLSearchParams('org=3'));
  let next = workContextParams(7, new URLSearchParams(''));
  assert.equal(next.get('org'), '3'); assert.equal(next.has('site'), false, '이전 고객사의 사업장을 남기지 않는다');
  rememberWorkContext(7, 'ADMIN', '/projects', new URLSearchParams(''));
  next = workContextParams(7, new URLSearchParams(''));
  assert.equal(next.has('org'), false, '전체 고객사를 고르면 기억한 고객사를 잇지 않는다');
  // 지도 화면 주소에 문맥이 없을 뿐이면(처음 들어옴) 기억을 지우지 않는다
  rememberWorkContext(7, 'CORP', '/map', new URLSearchParams('site=4&org=10'));
  rememberWorkContext(7, 'CORP', '/map', new URLSearchParams(''));
  assert.equal(workContextParams(7, new URLSearchParams('')).get('site'), '4');
});

test('로그아웃하면 지도 위치와 작업 대상 기억을 모두 지운다(서버 자료와는 관계없다)', () => {
  saveCamera(7, '2', 'map', cam(8));
  rememberWorkContext(7, 'ADMIN', '/map', new URLSearchParams('org=2&site=21'));
  clearViewState();
  assert.equal(loadCamera(7, '2', 'map'), null);
  assert.equal(workContextParams(7, new URLSearchParams('')).has('org'), false);
});

test('저장하지 않은 입력은 표시가 남아 있는 동안만 이동 확인 대상이다', () => {
  discardUnsavedChanges();
  assert.equal(hasUnsavedChanges(), false);
  markUnsaved('a', true); markUnsaved('b', true);
  assert.equal(hasUnsavedChanges(), true);
  markUnsaved('a', false);
  assert.equal(hasUnsavedChanges(), true, '다른 화면의 입력이 남아 있으면 계속 묻는다');
  markUnsaved('b', false);
  assert.equal(hasUnsavedChanges(), false);
  markUnsaved('c', true); discardUnsavedChanges();
  assert.equal(hasUnsavedChanges(), false, '이동을 확인하면 표시를 지운다');
});

test('액션 화면의 진단 이동은 모두 고객사와 사업장을 함께 넘긴다(관리자 고객사 필터가 사업장을 잃지 않게)', () => {
  const src = readFileSync(new URL('../src/renewal/pages/Action.tsx', import.meta.url), 'utf8');
  assert.equal(/to=\{`\/diagnosis\?site=/.test(src), false, '고객사 없는 /diagnosis?site= 링크가 없어야 한다');
  assert.ok(src.includes("journeyUrl('/diagnosis', { siteId, orgId })"));
});

test('설정 화면 상태 글: 저장값 오류(INVALID)를 정상 저장값처럼 말하지 않고, 저장 실패는 알림으로 보인다', () => {
  assert.deepEqual(settingsSaveState({ dirty: false, invalid: false, saveError: null }), { text: '저장된 설정입니다.', alert: false });
  assert.equal(settingsSaveState({ dirty: false, invalid: true, saveError: null }).text.includes('저장된 설정입니다'), false);
  assert.equal(settingsSaveState({ dirty: true, invalid: true, saveError: null }).text, '저장하지 않은 변경사항이 있습니다.');
  const failed = settingsSaveState({ dirty: true, invalid: false, saveError: '저장하지 못했습니다.' });
  assert.equal(failed.alert, true); assert.equal(failed.text, '저장하지 못했습니다.');
});
