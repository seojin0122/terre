import test from 'node:test';
import assert from 'node:assert/strict';
import { needsEvidenceSite, reportInputTarget } from '../src/lib/reportItemScope.ts';

const item = { id: 101, rule: 'corp', siteScoped: true, status: 'unmet', evidence: null, explanation: null,
  sites: [{ siteId: 12, siteName: '첫 사업장', status: 'met', evidence: { valueNum: 0 }, explanation: null },
    { siteId: 13, siteName: '다른 사업장', status: 'unmet', evidence: null, explanation: null }] };

test('사업장별 기업 입력은 선택한 사업장의 값과 번호만 사용한다', () => {
  const target = reportInputTarget(item, { org: 8 }, 12);
  assert.deepEqual(target.scope, { org: 8, site: 12 });
  assert.equal(target.item.evidence.valueNum, 0);
  assert.equal(target.item.status, 'met');
  assert.equal(reportInputTarget(item, { org: 8 }, 13).item.evidence, null);
});
test('사업장 미선택이나 응답에 없는 번호는 저장 대상으로 삼지 않는다', () => {
  assert.equal(reportInputTarget(item, {}, null), null);
  assert.equal(reportInputTarget(item, {}, 99999), null);
});
test('기업 공통 입력과 자동 근거의 사유에는 사업장 번호를 보내지 않는다', () => {
  for (const rule of ['map', 'diag', 'site', 'corp']) {
    const common = { ...item, rule, siteScoped: rule !== 'corp' };
    assert.equal(needsEvidenceSite(common), false);
    assert.deepEqual(reportInputTarget(common, { org: 8, site: 12 }, 12).scope, { org: 8 });
  }
});
