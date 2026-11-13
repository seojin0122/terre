import { useSearchParams } from 'react-router';
import { api } from '../lib/api';
import { customerId, selectCustomer } from '../lib/customerContext';
import { useLoad } from '../lib/useLoad';

interface Customer { id: number; name: string }

/** 계약 상태와 관계없이 관리자가 조회할 기업을 고른다. 로그인 계정은 바꾸지 않는다. */
export function AdminCustomerPicker() {
  const [params, setParams] = useSearchParams();
  const customers = useLoad(() => api.get<Customer[]>('/orgs'));
  const selected = customerId(params.get('org'));
  return <label className="admin-customer-pick"><span>조회 고객사</span>
    <select className="sel" aria-label="조회할 고객사" value={selected ?? ''} disabled={customers.loading}
      onChange={event => setParams(p => selectCustomer(p, customerId(event.target.value)), { replace: true })}>
      <option value="">{customers.loading ? '고객사 확인 중…' : '고객사 선택'}</option>
      {selected && customers.data && !customers.data.some(customer => customer.id === selected) && <option value={selected}>고객사를 찾을 수 없습니다</option>}
      {customers.data?.map(customer => <option key={customer.id} value={customer.id}>{customer.name}</option>)}
    </select>
    {customers.error && <button className="linkbtn" type="button" onClick={customers.reload}>다시 확인</button>}
  </label>;
}
