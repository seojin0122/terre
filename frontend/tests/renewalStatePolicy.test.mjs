// 화면 상태 유지 정책(고객사 · 사업장 유지, 화면별 지도 위치, 로그아웃 초기화, 저장하지 않은 입력)과
// 검토 지적(액션 → 진단 고객사, 설정 INVALID 안내)의 순수 규칙을 실제 모듈로 검사한다. 브라우저 화면 검사는 아니다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import {
  cameraKey, clearViewState, loadCamera, nextWorkContext, readWorkContext, rememberWorkContext, saveCamera, workContextParams,
} from '../src/renewal/lib/viewState.ts';
import { discardUnsavedChanges, hasUnsavedChanges, logoutAndLeave, markUnsaved, runConfirmed, shouldBlockNavigation } from '../src/renewal/lib/unsaved.ts';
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

const menu = (userId, role, path, query) => {
  const params = new URLSearchParams(query);
  const ctx = rememberWorkContext(userId, role, path, params);
  return workContextParams(ctx, params);
};

test('실제 왕복: 고객 업무(고객사 · 사업장) → 운영 관리 → 고객 업무 단추가 고객사 · 사업장을 잇는다', () => {
  clearViewState();
  menu(7, 'ADMIN', '/map', 'org=2&site=21');
  const ops = menu(7, 'ADMIN', '/admin/users', '');
  assert.equal(ops.get('org'), '2'); assert.equal(ops.get('site'), '21');
  assert.equal(workContextParams(readWorkContext(9), new URLSearchParams('')).has('org'), false, '다른 계정에는 잇지 않는다');
});

test('같은 고객사의 프로젝트 · 모니터링 · 종 검토를 거쳐도 사업장 선택을 잊지 않는다(재검토 1-A)', () => {
  clearViewState();
  menu(7, 'ADMIN', '/map', 'org=42&site=52');
  for (const path of ['/projects', '/monitoring', '/review', '/admin/customers']) {
    const links = menu(7, 'ADMIN', path, 'org=42');
    assert.equal(links.get('site'), '52', `${path}: 같은 고객사면 사업장을 잇는다`);
  }
  // 다른 고객사의 목록으로 가면 이전 고객사의 사업장을 섞지 않는다
  const other = menu(7, 'ADMIN', '/projects', 'org=43');
  assert.equal(other.get('org'), '43'); assert.equal(other.has('site'), false);
  // 프로젝트 상세(목록 아님)는 기억을 바꾸지 않는다
  menu(7, 'ADMIN', '/map', 'org=42&site=52');
  assert.equal(menu(7, 'ADMIN', '/projects/7', '').get('site'), '52');
});

test('전체 고객사를 고르면 그 렌더부터 메뉴에 이전 고객사가 남지 않는다(재검토 1-B)', () => {
  clearViewState();
  menu(7, 'ADMIN', '/projects', 'org=42');
  // 저장소를 지우기 전(같은 렌더)에도 계산된 작업 대상이 비어 있어야 한다
  const ctx = nextWorkContext(readWorkContext(7), 'ADMIN', '/projects', new URLSearchParams(''));
  assert.equal(ctx, null);
  assert.equal(workContextParams(ctx, new URLSearchParams('')).has('org'), false);
  // 컨설턴트의 목록(고객사 고르기 없음)은 기억을 지우지 않는다
  menu(8, 'CONSULTANT', '/map', 'org=5&site=9');
  assert.equal(menu(8, 'CONSULTANT', '/projects', '').get('site'), '9');
});

test('목록 주소에 사업장까지 있으면(고객사 조회 링크 · 뒤로 가기) 기억한 다른 사업장 대신 그 사업장을 잇는다(재검토2 2)', () => {
  clearViewState();
  menu(7, 'ADMIN', '/map', 'org=42&site=53');                       // 다른 사업장으로 작업 중
  const back = menu(7, 'ADMIN', '/admin/customers', 'org=42&site=52');   // 뒤로 가기로 고객사 조회(사업장 52) 화면
  assert.equal(back.get('site'), '52');
  const ops = menu(7, 'ADMIN', '/admin/users', '');                 // 운영 관리 왕복
  assert.equal(ops.get('site'), '52', '화면에 보인 사업장과 기억이 같다');
  // 고객사만 있는 목록 주소는 지금처럼 같은 고객사의 기억을 잇는다
  assert.equal(menu(7, 'ADMIN', '/projects', 'org=42').get('site'), '52');
});

test('사업장 화면에서 사업장 선택을 해제하면 그 사업장을 다시 잇지 않고, 주소 없이 들어오면 기억을 쓴다', () => {
  clearViewState();
  menu(7, 'CORP', '/map', 'org=10&site=4');
  assert.equal(menu(7, 'CORP', '/map', 'org=10').has('site'), false, '해제한 사업장을 메뉴에 붙이지 않는다');
  menu(7, 'CORP', '/diagnosis', 'org=10&site=5');
  assert.equal(menu(7, 'CORP', '/map', '').get('site'), '5', '주소 없이 들어오면(처음) 기억한 사업장');
});

test('고객사를 바꾸면 이전 고객사의 사업장을 잇지 않는다', () => {
  clearViewState();
  menu(7, 'ADMIN', '/diagnosis', 'org=2&site=21');
  assert.equal(menu(7, 'ADMIN', '/home', '').get('site'), '21');
  menu(7, 'ADMIN', '/map', 'org=3');
  const after = menu(7, 'ADMIN', '/admin/users', '');
  assert.equal(after.get('org'), '3'); assert.equal(after.has('site'), false);
});

test('로그아웃하면 지도 위치와 작업 대상 기억을 모두 지운다(서버 자료와는 관계없다)', () => {
  saveCamera(7, '2', 'map', cam(8));
  menu(7, 'ADMIN', '/map', 'org=2&site=21');
  clearViewState();
  assert.equal(loadCamera(7, '2', 'map'), null);
  assert.equal(readWorkContext(7), null);
});

test('저장하지 않은 입력: 다른 주소로 가는 이동만 묻고, 지금 주소를 다시 누르는 것은 묻지 않는다(재검토 2-B)', () => {
  discardUnsavedChanges();
  const at = (pathname, search = '') => ({ pathname, search });
  assert.equal(shouldBlockNavigation(at('/diagnosis', '?site=1'), at('/map')), false, '입력이 없으면 막지 않는다');
  markUnsaved('form', true);
  assert.equal(shouldBlockNavigation(at('/diagnosis', '?site=1'), at('/map')), true, '메뉴 · 본문 링크 · 뒤로 가기(다른 주소)');
  assert.equal(shouldBlockNavigation(at('/diagnosis', '?site=1'), at('/diagnosis', '?site=2')), true, '사업장 바꾸기(주소 검색어)');
  assert.equal(shouldBlockNavigation(at('/diagnosis', '?site=1'), at('/diagnosis', '?site=1')), false, '같은 주소는 입력이 남는다');
  assert.equal(shouldBlockNavigation(at('/diagnosis', '?org=3&site=1'), at('/diagnosis', '?site=1&org=3')), false, '검색어 순서만 다른 같은 화면');
  assert.equal(hasUnsavedChanges(), true, '같은 메뉴를 눌러도 보호가 꺼지지 않는다');
});

test('확인한 동작 안의 이동만 다시 묻지 않고, 그 뒤 이동은 다시 묻는다 · 입력 표시는 화면이 사라질 때만 지운다', () => {
  discardUnsavedChanges();
  markUnsaved('form', true);
  let inside = null;
  runConfirmed(() => { inside = shouldBlockNavigation({ pathname: '/diagnosis', search: '' }, { pathname: '/map', search: '' }); });
  assert.equal(inside, false);
  assert.equal(hasUnsavedChanges(), true, '확인했다고 남아 있는 입력의 보호를 지우지 않는다');
  assert.equal(shouldBlockNavigation({ pathname: '/diagnosis', search: '' }, { pathname: '/map', search: '' }), true);
  markUnsaved('form', false);   // 입력 화면이 사라짐(언마운트) 또는 저장 · 되돌림
  assert.equal(hasUnsavedChanges(), false);
});

test('로그아웃이 실패하면 입력 보호를 지우지 않고 다음 이동도 다시 묻는다 · 성공하면 정리하고 이동한다(재검토2 1)', async () => {
  discardUnsavedChanges();
  markUnsaved('form', true);
  const at = (pathname) => ({ pathname, search: '' });
  let left = 0;
  await assert.rejects(logoutAndLeave(async () => { throw new TypeError('Failed to fetch'); }, () => { left++; }));
  assert.equal(left, 0, '실패하면 로그인 화면으로 가지 않는다');
  assert.equal(hasUnsavedChanges(), true, '실패하면 보호가 남는다');
  assert.equal(shouldBlockNavigation(at('/diagnosis'), at('/map')), true, '실패 뒤 메뉴 · 뒤로 이동은 다시 묻는다');

  let blockedAtLeave = null;
  await logoutAndLeave(async () => {}, () => { left++; blockedAtLeave = shouldBlockNavigation(at('/diagnosis'), at('/login')); });
  assert.equal(left, 1);
  assert.equal(blockedAtLeave, false, '성공하면 로그인 화면 이동을 막지 않는다');
  assert.equal(hasUnsavedChanges(), false);
  const shell = readFileSync(new URL('../src/renewal/layout/Shell.tsx', import.meta.url), 'utf8');
  assert.ok(shell.includes('await logoutAndLeave(logout,'), '로그아웃 단추가 이 순서를 쓴다');
});

test('진단 입력 보호는 저장 응답 전까지 유지된다(재검토 2-C) · 이력 보기는 확인을 거친다 · 모든 이동은 공통 차단을 거친다', () => {
  const src = readFileSync(new URL('../src/renewal/pages/Diagnosis.tsx', import.meta.url), 'utf8');
  assert.ok(src.includes('useUnsavedChanges(unsaved);'), '요청 중(busy)에도 보호를 끄지 않는다');
  assert.ok(/onView=\{id => leaveGuard\(/.test(src), '이전 진단 보기는 입력 카드를 내리므로 먼저 묻는다');
  // 실제 진입점(index.html → src/main.tsx → RenewalApp)이 데이터 라우터이고, 그 안에 공통 차단이 붙어 있어야 한다
  const html = readFileSync(new URL('../index.html', import.meta.url), 'utf8');
  assert.ok(html.includes('src="/src/main.tsx"'), '진입점이 바뀌면 이 검사도 함께 바꾼다');
  const main = readFileSync(new URL('../src/main.tsx', import.meta.url), 'utf8');
  assert.ok(main.includes('createBrowserRouter') && main.includes('<RenewalApp />'), '앱 전체가 데이터 라우터 안에 있다');
  const app = readFileSync(new URL('../src/renewal/RenewalApp.tsx', import.meta.url), 'utf8');
  assert.ok(app.includes('<NavigationGuard />'), '앱 안의 모든 이동은 공통 라우터 차단을 거친다');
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
