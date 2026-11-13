import assert from 'node:assert/strict';
import { test } from 'node:test';
import { customerId, customerSites, selectedCustomerSite, selectCustomer } from '../src/renewal/lib/customerContext.ts';

const sites = [{ id: 11, orgId: 1, name: 'A 사업장' }, { id: 12, orgId: 1, name: 'A 두 번째' }, { id: 21, orgId: 2, name: 'B 사업장' }];

test('관리자는 고객사를 선택하기 전이나 잘못된 기업 번호로 전체 사업장을 보지 않는다', () => {
  for (const value of [null, '', '0', '-1', '1e2', '2x', '9007199254740992']) {
    assert.equal(customerId(value), null);
    assert.deepEqual(customerSites(sites, 'ADMIN', value), []);
  }
});

test('A에서 B로 바꾸는 렌더부터 B 사업장만 선택 가능하고 A 사업장을 대신 표시하지 않는다', () => {
  const a = customerSites(sites, 'ADMIN', '1');
  const b = customerSites(sites, 'ADMIN', '2');
  assert.deepEqual(a.map(site => site.id), [11, 12]);
  assert.deepEqual(b.map(site => site.id), [21]);
  assert.equal(selectedCustomerSite(b, 'ADMIN', 11), null);
  assert.equal(selectedCustomerSite(b, 'ADMIN', 0)?.id, 21);
  assert.equal(selectedCustomerSite(customerSites(sites, 'ADMIN', '3'), 'ADMIN', 0), null);
});

test('기업 전환은 기존 URL을 변형하지 않고 사업장·진단·활동·보고서 범위를 지운다', () => {
  const before = new URLSearchParams('org=1&site=11&scopeSite=11&assessment=40&issue=X&activity=A&evidence=9&project=3&fw=GRI');
  const after = selectCustomer(before, 2);
  assert.equal(before.get('site'), '11');
  assert.equal(before.get('org'), '1');
  assert.equal(after.toString(), 'org=2&fw=GRI');
  assert.equal(selectCustomer(after, null).toString(), 'fw=GRI');
});

test('기업 담당자와 컨설턴트는 고객사를 골랐어도 전체 사업장 전환 목록을 유지한다', () => {
  assert.equal(customerSites(sites, 'CORP', '2'), sites);
  assert.equal(customerSites(sites, 'CONSULTANT', null), sites);
  assert.equal(customerSites(sites, 'CONSULTANT', '1'), sites);
  assert.equal(customerSites(sites, 'CONSULTANT', '2'), sites);
});

test('기업 담당자와 컨설턴트의 기존 고객사별 첫 사업장 선택을 유지한다', () => {
  for (const role of ['CORP', 'CONSULTANT']) {
    assert.equal(selectedCustomerSite(sites, role, 0, '2')?.id, 21);
    assert.equal(selectedCustomerSite(sites, role, 999, '2')?.id, 21);
    assert.equal(selectedCustomerSite(sites, role, 11, '2')?.id, 11);
    assert.equal(selectedCustomerSite(sites, role, 0, '3'), null);
    assert.equal(selectedCustomerSite(sites, role, 0)?.id, 11);
  }
});
