// 화면 상태 보관(서버 자료가 아니다): 지도 위치 · 확대와 마지막 작업 고객사 · 사업장.
// 세션 저장소에 둔다. 새로고침 · 뒤로 가기에는 이어지고, 탭을 닫거나 로그아웃하면 사라진다.
// 열쇠에 계정 번호(관리자는 조회 고객사까지)를 넣어 다른 계정 · 다른 고객사의 상태가 섞이지 않게 한다.

const PREFIX = 'terre.view.';
const memory = new Map<string, string>();

function storage(): Storage | null {
  try { return typeof window !== 'undefined' ? window.sessionStorage : null; } catch { return null; }
}
function read<T>(key: string): T | null {
  let raw: string | null = memory.get(key) ?? null;
  try { raw = storage()?.getItem(key) ?? raw; } catch { /* 저장소를 못 쓰면 메모리 값만 쓴다 */ }
  if (!raw) return null;
  try { return JSON.parse(raw) as T; } catch { return null; }
}
function write(key: string, value: unknown) {
  const raw = JSON.stringify(value);
  memory.set(key, raw);
  try { storage()?.setItem(key, raw); } catch { /* 저장소를 못 쓰면 메모리에만 둔다 */ }
}
function remove(key: string) {
  memory.delete(key);
  try { storage()?.removeItem(key); } catch { /* 무시 */ }
}

/** 로그아웃 · 다른 계정 로그인: 이 탭의 화면 상태를 모두 지운다(서버 자료는 그대로) */
export function clearViewState() {
  [...memory.keys()].forEach(k => memory.delete(k));
  const s = storage();
  if (!s) return;
  try {
    const keys: string[] = [];
    for (let i = 0; i < s.length; i++) { const k = s.key(i); if (k?.startsWith(PREFIX)) keys.push(k); }
    keys.forEach(k => s.removeItem(k));
  } catch { /* 무시 */ }
}

// ── 지도 위치 · 확대(화면별) ─────────────────────────────────────
export interface Camera { center: [number, number]; zoom: number; pitch: number; bearing: number }
/** 지도 메뉴와 진단 화면은 같은 지도를 쓰지만 위치를 따로 기억한다 */
export type CameraScreen = 'map' | 'diagnosis';
/** 진단 화면 위치는 어느 사업장을 보던 위치인지 함께 둔다(다른 사업장이면 그 사업장으로 맞춘다) */
export interface SavedCamera extends Camera { siteId?: number | null }

/** 범위: 관리자는 조회 고객사마다, 기업 담당자 · 컨설턴트는 계정 하나에 하나 */
export const cameraKey = (userId: number, scope: string | null, screen: CameraScreen) => `${PREFIX}cam:${userId}:${scope ?? '-'}:${screen}`;
export function saveCamera(userId: number, scope: string | null, screen: CameraScreen, camera: SavedCamera) {
  if (![camera.zoom, camera.pitch, camera.bearing, ...camera.center].every(Number.isFinite)) return;
  write(cameraKey(userId, scope, screen), camera);
}
export function loadCamera(userId: number, scope: string | null, screen: CameraScreen): SavedCamera | null {
  const c = read<SavedCamera>(cameraKey(userId, scope, screen));
  return c && Array.isArray(c.center) && [c.zoom, ...c.center].every(Number.isFinite) ? c : null;
}

// ── 마지막 작업 고객사 · 사업장 ──────────────────────────────────
/** 사업장까지 주소에 담는 화면: 주소가 곧 작업 대상이다(사업장을 빼면 사업장 선택을 해제한 것) */
const SITE_PATHS = ['/map', '/diagnosis', '/action', '/report', '/materials'];
/** 고객사만 주소에 담는 목록 화면: 같은 고객사면 앞서 고른 사업장을 그대로 잇는다 */
const LIST_PATHS = ['/projects', '/monitoring', '/review', '/admin/customers'];
const workKey = (userId: number) => `${PREFIX}work:${userId}`;
export interface WorkContext { org?: string; site?: string }

/**
 * 지금 주소에서 작업 대상(고객사 · 사업장)을 정한다. 렌더할 때 바로 계산해 메뉴 링크에 쓰고, 그 값을 저장한다.
 * - 사업장 화면: 주소의 고객사 · 사업장이 그대로 작업 대상(주소에 둘 다 없으면 기억한 값)
 * - 목록 화면: 주소에 사업장까지 있으면(고객사 조회 링크 · 뒤로 가기) 그 사업장. 고객사만 있으면 같은 고객사일 때 기억한 사업장을 잇고,
 *   다른 고객사면 사업장 없이. 관리자가 고객사를 비우면(전체 고객사) 비운다
 * - 그 밖의 화면(홈 · 운영 관리 · 프로젝트 상세): 기억한 값 그대로
 */
export function nextWorkContext(saved: WorkContext | null, role: string | undefined, pathname: string, params: URLSearchParams): WorkContext | null {
  const org = params.get('org') || undefined;
  const site = params.get('site') || undefined;
  if (SITE_PATHS.includes(pathname)) return org || site ? { org, site } : saved;
  if (LIST_PATHS.includes(pathname)) {
    if (!org) return role === 'ADMIN' ? null : site ? { ...saved, site } : saved;
    if (site) return { org, site };
    return saved?.org === org ? { org, site: saved.site } : { org };
  }
  return saved;
}

export const readWorkContext = (userId: number) => read<WorkContext>(workKey(userId));
export function saveWorkContext(userId: number, context: WorkContext | null) {
  if (context && (context.org || context.site)) write(workKey(userId), context); else remove(workKey(userId));
}
/** 시험 · 간단한 호출용: 주소를 보고 정한 작업 대상을 저장하고 돌려준다 */
export function rememberWorkContext(userId: number, role: string | undefined, pathname: string, params: URLSearchParams) {
  const next = nextWorkContext(readWorkContext(userId), role, pathname, params);
  saveWorkContext(userId, next);
  return next;
}

/** 메뉴 링크용: 주소에 없는 고객사 · 사업장을 작업 대상에서 채운다. 다른 고객사의 사업장은 섞지 않는다 */
export function workContextParams(context: WorkContext | null, current: URLSearchParams): URLSearchParams {
  const next = new URLSearchParams(current);
  const org = current.get('org') ?? context?.org;
  if (!current.has('org') && context?.org) next.set('org', context.org);
  if (!current.has('site') && context?.site && (!org || context.org === org)) next.set('site', context.site);
  return next;
}
