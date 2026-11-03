import { createRoot } from 'react-dom/client';
import { api, authApi, USE_MOCK, type Site, type SiteBody } from '../src/lib/api';

// 이 준비 페이지는 로컬 개발용 mock 외에는 계정·사업장을 읽거나 만들지 않는다.
if (!import.meta.env.DEV || import.meta.env.VITE_MOCK_API !== 'true' || !USE_MOCK) {
  throw new Error('139 합성 자료 준비는 개발용 mock에서만 실행합니다.');
}

await authApi.login({ email: 'corp@terre.dev', password: 'mock' });
const existing = await api.get<Site[]>('/sites');
for (const [name, lat, lng] of [['합성 139 첫 사업장', 34.939, 127.503], ['합성 139 두 번째 사업장', 35.206, 128.617]] as const) {
  if (existing.some(site => site.name === name)) continue;
  const body: SiteBody = { name, lat, lng, industryCode: null, areaHa: null, boundary: null,
    energySource: null, activityNote: null, processText: null, scaleText: null, materialText: null };
  await api.post<Site>('/sites', body);
}
const sites = await api.get<Site[]>('/sites');

export function JourneyDefaultFixture() {
  return <main style={{ fontFamily: 'sans-serif', padding: 24, lineHeight: 1.8 }}>
    <h1>139 합성 자료 준비 완료</h1>
    <p>이 탭에서 아래 링크를 열면 실제 App의 URL·선택·지도를 확인할 수 있습니다. 다른 탭은 sessionStorage가 별도입니다.</p>
    <p><a href="/map">일반 지도: 미선택 유지</a> | <a href="/diagnosis?framework=TNFD">진단 직접 진입</a> | <a href="/action?framework=TNFD">액션 직접 진입</a> | <a href="/report?framework=TNFD">보고서 직접 진입</a></p>
    <p><a href={`/action?site=${sites[1]?.id ?? sites[0]?.id}&org=10&framework=TNFD`}>명시적 두 번째 사업장</a> | <a href="/action?site=999999&org=10">없는 사업장 유지</a> | <a href="/diagnosis?org=20">다른 기업으로 자동 선택 금지</a></p>
    <h2>현재 mock 사업장 목록(서버 순서)</h2>
    <ul>{sites.map(site => <li key={site.id}>{site.id} / {site.orgId} / {site.name} / {site.lng}, {site.lat}</li>)}</ul>
    <p>실제 배포 API·DB 검증은 아닙니다. 보호종·지역 카드 자동 연결은 별도138번 범위입니다.</p>
  </main>;
}
createRoot(document.getElementById('root')!).render(<JourneyDefaultFixture />);
