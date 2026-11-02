// 시나리오 B 용 테스트 계정·사업장 준비 (S15P31C107-126). 측정 전에 한 번만 돈다(사용자 1명, 1회).
// loadtest-01@example.com ~ loadtest-NN 을 가입시키고, 사업장이 없으면 1개씩 등록한다. 이미 있으면 건너뛴다.
// 측정 본 시나리오(a·b)는 데이터를 바꾸지 않고, 이 스크립트만 쓰기 요청을 한다. 정리는 docs/09 의 "테스트 데이터 정리".
//   k6 run -e LOADTEST_PASSWORD=... scripts/loadtest/setup-accounts.js
import http from 'k6/http';
import { check, fail } from 'k6';
import { BASE, PLACES } from './lib.js';

const ACCOUNTS = Number(__ENV.ACCOUNTS || 10);
const PASSWORD = __ENV.LOADTEST_PASSWORD;
const json = { headers: { 'Content-Type': 'application/json' } };

export const options = { vus: 1, iterations: 1 };

export default function () {
  if (!PASSWORD) fail('LOADTEST_PASSWORD 가 없습니다');
  for (let i = 1; i <= ACCOUNTS; i++) {
    const no = String(i).padStart(2, '0');
    const email = `loadtest-${no}@example.com`;
    http.cookieJar().clear(BASE);

    let res = http.post(`${BASE}/api/v1/auth/login`, JSON.stringify({ email, password: PASSWORD }), json);
    if (res.status !== 200) {
      res = http.post(`${BASE}/api/v1/auth/signup`, JSON.stringify({
        email, password: PASSWORD, name: `부하테스트 ${no}`, orgName: `부하테스트 기업 ${no}`, agreedTerms: true,
      }), json);
      if (!check(res, { 'signup 201': r => r.status === 201 })) fail(`${email} 가입 실패: ${res.status} ${res.body}`);
    }

    const sites = http.get(`${BASE}/api/v1/sites`);
    if (sites.status !== 200) fail(`${email} 사업장 조회 실패: ${sites.status}`);
    if (sites.json().length === 0) {
      const [lng, lat] = PLACES[(i - 1) % PLACES.length];
      res = http.post(`${BASE}/api/v1/sites`, JSON.stringify({ name: `부하테스트 사업장 ${no}`, lat, lng }), json);
      if (!check(res, { 'site 201': r => r.status === 201 })) fail(`${email} 사업장 등록 실패: ${res.status} ${res.body}`);
    }
    console.log(`${email} 준비됨`);
  }
}
