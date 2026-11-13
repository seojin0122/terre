import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { api, type Site } from '../../lib/api';
import { useLoad } from '../../lib/useLoad';
import { PageHead } from '../../layout/Shell';
import { Empty, Loading } from '../../components/Common';
import { selectCustomer } from '../../lib/customerContext';

interface Customer { id: number; name: string; contractStatus: string }
const CONTRACT: Record<string, string> = { NONE: '계약 없음', ACTIVE: '실행 계약 중', ENDED: '계약 종료' };

/** 다른 계정으로 로그인하지 않고, 관리자의 권한으로 선택한 고객사 업무 화면을 조회한다. */
export function AdminCustomers() {
  const [params] = useSearchParams();
  const [query, setQuery] = useState('');
  const customers = useLoad(() => api.get<Customer[]>('/orgs'));
  const sites = useLoad(() => api.get<Site[]>('/sites'));
  if (!customers.data) return <Loading error={customers.error} />;
  const rows = customers.data.filter(customer => customer.name.toLocaleLowerCase().includes(query.trim().toLocaleLowerCase()));
  const link = (path: string, id: number) => `${path}?${selectCustomer(params, id)}`;
  return <div className="page">
    <PageHead title="고객사 조회" desc="고객사를 선택해 기업 담당자의 업무 화면을 확인합니다. 로그인한 관리자 계정과 자료별 접근 권한은 유지됩니다." />
    <section className="card">
      <div className="card-h"><h2>고객사 <small>· {customers.data.length}곳</small></h2>
        <input className="inp" value={query} onChange={event => setQuery(event.target.value)} aria-label="고객사 이름 검색" placeholder="고객사 이름 검색" /></div>
      {rows.length ? <table className="tbl"><thead><tr><th>고객사</th><th>실행 계약</th><th>사업장</th><th>기업 업무 화면</th></tr></thead>
        <tbody>{rows.map(customer => <tr key={customer.id}>
          <td><b>{customer.name}</b></td><td>{CONTRACT[customer.contractStatus] ?? customer.contractStatus}</td>
          <td>{sites.data ? `${sites.data.filter(site => site.orgId === customer.id).length}곳` : sites.error ? '확인하지 못함' : '확인 중'}</td>
          <td><div className="btns left" style={{ margin: 0 }}>
            <Link className="mini" to={link('/map', customer.id)}>지도 보기</Link>
            <Link className="mini" to={link('/diagnosis', customer.id)}>진단 보기</Link>
            <Link className="mini" to={link('/report', customer.id)}>보고서 보기</Link>
          </div></td>
        </tr>)}</tbody></table>
        : <Empty icon="users" title={query ? '검색 결과가 없습니다' : '등록된 고객사가 없습니다'} />}
      {sites.error && <p role="alert">사업장 수를 확인하지 못했습니다. <button className="linkbtn" onClick={sites.reload}>다시 확인</button></p>}
    </section>
  </div>;
}
