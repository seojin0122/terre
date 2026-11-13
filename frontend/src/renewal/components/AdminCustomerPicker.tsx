import { Link, useSearchParams } from 'react-router';
import { api } from '../lib/api';
import { customerId, selectCustomer } from '../lib/customerContext';
import { useLoad } from '../lib/useLoad';

interface Customer { id: number; name: string }

/**
 * 관리자가 지금 어느 고객사 화면을 보고 있는지 카드 맨 위 한 곳에 보여 주고, 그 자리에서 바꾼다.
 * 로그인 계정 · 역할은 그대로이고 주소의 기업 범위(?org=)만 바뀐다(바꾸면 앞 기업의 사업장 · 진단 선택을 비운다).
 * 입력 · 진단 실행 · 근거 설명은 기업 담당자 권한이라 관리자에게는 보기 전용이다.
 */
export function AdminCustomerBar() {
  const [params, setParams] = useSearchParams();
  const customers = useLoad(() => api.get<Customer[]>('/orgs'));
  const selected = customerId(params.get('org'));
  const known = !selected || !customers.data || customers.data.some(customer => customer.id === selected);
  const list = `/admin/customers${selected ? `?org=${selected}` : ''}`;
  return (
    <div className={`admin-context ${selected ? '' : 'none'}`} role="region" aria-label="조회 중인 고객사">
      <div className="admin-context-in">
        <div className="admin-context-h">
          <span>{selected ? '조회 중인 고객사' : '조회할 고객사를 고르세요'}<small>보기 전용</small></span>
          <Link className="linkbtn" to={list}>고객사 목록</Link>
        </div>
        <select className="sel" aria-label="조회할 고객사" value={selected ?? ''} disabled={customers.loading && !customers.data}
          onChange={event => setParams(p => selectCustomer(p, customerId(event.target.value)), { replace: true })}>
          {!selected && <option value="">{customers.loading ? '고객사 확인 중…' : '고객사 선택'}</option>}
          {!known && <option value={selected ?? ''}>찾을 수 없는 고객사</option>}
          {customers.data?.map(customer => <option key={customer.id} value={customer.id}>{customer.name}</option>)}
        </select>
        {!selected && <p>고른 기업의 지도 · 진단 · 액션 · 보고서를 기업 담당자가 보는 모습 그대로 보여 줍니다. 입력과 진단 실행은 기업 담당자만 할 수 있습니다.</p>}
        {customers.error && <p role="alert">고객사 목록을 불러오지 못했습니다. <button className="linkbtn" type="button" onClick={customers.reload}>다시 시도</button></p>}
      </div>
    </div>
  );
}
