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
/** 고객사 · 사업장을 다루는 화면. 이 화면들의 주소에 있는 고객사 · 사업장을 작업 대상으로 기억한다 */
const WORK_PATHS = ['/map', '/diagnosis', '/action', '/report', '/materials', '/projects', '/monitoring', '/review', '/admin/customers'];
/** 고객사 칸을 비우는 것이 '전체 고객사'를 고른 뜻인 목록 화면(관리자) */
const ALL_CUSTOMER_PATHS = ['/projects', '/monitoring', '/review', '/admin/customers'];
const workKey = (userId: number) => `${PREFIX}work:${userId}`;
interface WorkContext { org?: string; site?: string }

/**
 * 주소가 바뀔 때마다 부른다. 작업 화면 주소에 고객사 · 사업장이 있으면 기억하고,
 * 관리자가 목록 화면에서 고객사를 비우면(전체 고객사) 기억을 지운다. 그 밖의 화면(홈 · 운영 관리)은 건드리지 않는다
 */
export function rememberWorkContext(userId: number, role: string | undefined, pathname: string, params: URLSearchParams) {
  const path = pathname.replace(/\/\d+$/, '');
  if (!WORK_PATHS.includes(path)) return;
  const org = params.get('org') ?? undefined;
  const site = params.get('site') ?? undefined;
  if (org || site) { write(workKey(userId), { org, site } satisfies WorkContext); return; }
  if (role === 'ADMIN' && ALL_CUSTOMER_PATHS.includes(path)) remove(workKey(userId));
}

/** 주소에 고객사 · 사업장이 없을 때(홈 · 운영 관리 화면) 메뉴 이동에 이어 줄 마지막 작업 대상 */
export function workContextParams(userId: number, current: URLSearchParams): URLSearchParams {
  if (current.has('org') || current.has('site')) return current;
  const saved = read<WorkContext>(workKey(userId));
  const next = new URLSearchParams(current);
  if (saved?.org) next.set('org', saved.org);
  if (saved?.site) next.set('site', saved.site);
  return next;
}
