import assert from 'node:assert/strict';
import { test } from 'node:test';
import { adminMode, customerId, customerRows, customerSites, selectedCustomerSite, selectCustomer, staffOrgIds } from '../src/renewal/lib/customerContext.ts';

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

test('관리자 메뉴는 운영 관리 화면(/admin/*)과 그 밖의 고객 업무 화면으로 나뉘고, 고객사 조회는 고객 업무다', () => {
  for (const path of ['/map', '/diagnosis', '/report', '/projects', '/monitoring', '/review', '/admin/customers']) assert.equal(adminMode(path), 'customer', path);
  for (const path of ['/admin/users', '/admin/settings', '/admin/layers', '/admin/uploads']) assert.equal(adminMode(path), 'ops', path);
});

test('고객사 조회 목록은 실행 계약 중인 기업을 먼저, 같은 상태끼리는 이름 순으로 두고 상태 · 이름으로 거른다', () => {
  const list = [
    { id: 1, name: '하늘', contractStatus: 'NONE' }, { id: 2, name: '가람', contractStatus: 'ACTIVE' },
    { id: 3, name: '나무', contractStatus: 'ENDED' }, { id: 4, name: '다솜', contractStatus: 'ACTIVE' }, { id: 5, name: '가온', contractStatus: 'NONE' },
  ];
  assert.deepEqual(customerRows(list, '', '').map(c => c.id), [2, 4, 5, 1, 3]);
  assert.deepEqual(customerRows(list, 'NONE', '').map(c => c.id), [5, 1]);
  assert.deepEqual(customerRows(list, '', ' 가 ').map(c => c.id), [2, 5]);
  assert.deepEqual(customerRows(list, 'ENDED', '가람'), []);
  assert.deepEqual(list.map(c => c.id), [1, 2, 3, 4, 5], '원래 목록 순서는 바꾸지 않는다');
});

test('관리자 · 컨설턴트만 있는 기업은 고객사가 아니고, 기업 담당자가 한 명이라도 있으면 고객사다', () => {
  const users = [
    { orgId: 1, role: 'ADMIN' }, { orgId: 2, role: 'CONSULTANT' }, { orgId: 2, role: 'CONSULTANT' },
    { orgId: 3, role: 'CORP' }, { orgId: 4, role: 'CORP' }, { orgId: 4, role: 'CONSULTANT' }, { orgId: null, role: 'ADMIN' },
  ];
  assert.deepEqual([...staffOrgIds(users)].sort(), [1, 2]);
  assert.equal(staffOrgIds([]).size, 0, '계정이 없으면 아무 기업도 빼지 않는다');
});
