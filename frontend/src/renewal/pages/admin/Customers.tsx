import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { api } from '../../lib/api';
import { useLoad } from '../../lib/useLoad';
import { PageHead } from '../../layout/Shell';
import { Empty, Loading } from '../../components/Common';
import { Icon } from '../../components/Icon';
import { customerId, customerRows, selectCustomer, staffOrgIds } from '../../lib/customerContext';
import { journeySearch } from '../../lib/journey';

interface Customer { id: number; name: string; contractStatus: string; plan: string; users: number; sites: number; projects: number }
type Contract = '' | 'ACTIVE' | 'NONE' | 'ENDED';
const CONTRACT: Record<string, string> = { ACTIVE: '실행 계약 중', NONE: '계약 없음', ENDED: '계약 종료' };
const CONTRACT_DOT: Record<string, string> = { ACTIVE: 'done', NONE: '', ENDED: 'open' };

/**
 * 관리자 고객사 조회. 고객사를 고르면 다른 계정으로 로그인하지 않고, 관리자 권한 그대로
 * 그 기업 담당자가 보는 지도 · 진단 · 액션 · 보고서를 보기 전용으로 연다.
 * 한 줄에 동작은 하나(열기)만 둔다. 진단 · 보고서는 연 뒤 왼쪽 메뉴로 옮겨 간다.
 */
export function AdminCustomers() {
  const [params] = useSearchParams();
  const nav = useNavigate();
  const [query, setQuery] = useState('');
  const [contract, setContract] = useState<Contract>('');
  const customers = useLoad(() => api.get<Customer[]>('/admin/orgs'));
  const users = useLoad(() => api.get<{ orgId: number | null; role: string }[]>('/admin/users'));
  if (!customers.data || !users.data) return <Loading error={customers.error ?? users.error} />;
  // 관리자 · 컨설턴트 소속 기업은 고객사 목록에서 뺀다
  const staff = staffOrgIds(users.data);
  const all = customers.data.filter(customer => !staff.has(customer.id));
  const recentId = customerId(params.get('org'));
  const recent = all.find(customer => customer.id === recentId);
  const q = query.trim();
  const rows = customerRows(all, contract, query);
  const open = (id: number) => `/map?${selectCustomer(params, id)}`;
  const filters: [Contract, string][] = [['', '전체'], ['ACTIVE', CONTRACT.ACTIVE], ['NONE', CONTRACT.NONE], ['ENDED', CONTRACT.ENDED]];
  const count = (k: Contract) => (k ? all.filter(customer => customer.contractStatus === k).length : all.length);
  return (
    <div className="page admin-customers">
      <PageHead title="고객사 조회" />
      {recent && <div className="admin-recent">
        <span>최근에 보던 고객사</span><b>{recent.name}</b>
        <Link className="primary sm" to={`/map${journeySearch(params, '/map')}`}>이어서 보기</Link>
      </div>}
      <section className="card">
        <div className="admin-list-h">
          <div className="admin-filter" role="group" aria-label="실행 계약 상태로 거르기">
            {filters.map(([k, n]) => <button key={k} type="button" className={contract === k ? 'on' : ''} aria-pressed={contract === k} onClick={() => setContract(k)}>
              {n} <span className="num">{count(k)}</span></button>)}
          </div>
          <input className="inp" type="search" value={query} onChange={event => setQuery(event.target.value)} aria-label="고객사 이름으로 찾기" placeholder="고객사 이름으로 찾기" />
        </div>
        {rows.length ? <table className="tbl admin-table">
          <thead><tr><th>고객사</th><th>실행 계약</th><th className="r">사업장</th><th className="r">고객 프로젝트</th><th className="r">계정</th><th><span className="sr-only">열기</span></th></tr></thead>
          <tbody>{rows.map(customer => (
            <tr key={customer.id} className={customer.id === recentId ? 'cur' : ''} onClick={() => nav(open(customer.id))}>
              <td><b>{customer.name}</b>{customer.id === recentId && <small>최근에 봄</small>}</td>
              <td><span className={`st ${CONTRACT_DOT[customer.contractStatus] ?? ''}`}>{CONTRACT[customer.contractStatus] ?? customer.contractStatus}</span></td>
              <td className="num r">{customer.sites ? `${customer.sites}곳` : <span className="muted">없음</span>}</td>
              <td className="num r">{customer.projects ? `${customer.projects}건` : <span className="muted">없음</span>}</td>
              <td className="num r">{customer.users}명</td>
              <td className="r"><Link className="row-open" to={open(customer.id)} onClick={event => event.stopPropagation()} aria-label={`${customer.name} 기업 화면 열기`}>
                열기<Icon name="chevron" size={14} /></Link></td>
            </tr>))}</tbody>
        </table>
          : <Empty icon="users" title={q ? `'${q}'에 맞는 고객사가 없습니다` : '이 상태의 고객사가 없습니다'}
            action={<button className="ghost sm" type="button" onClick={() => { setQuery(''); setContract(''); }}>전체 보기</button>} />}
      </section>
    </div>
  );
}
