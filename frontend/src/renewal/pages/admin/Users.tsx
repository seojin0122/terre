// 관리자: 계정 관리(기능명세 32행). 가입자 목록, 컨설턴트 권한 부여 · 회수(역할), 계정 정지,
// 기업의 실행 계약 상태(모니터링 · 고객 프로젝트 접근용)와 플랜(열람 제한을 켰을 때 적용)
// 계정과 기업은 탭으로 나눈다. 역할 변경 · 정지 · 가입 거절은 되묻고 적용하고, 승인 · 정지 해제는 바로 적용한다.

import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { api } from '../../lib/api';
import { useAuth } from '../../lib/auth';
import { ROLE_NAME } from '../../lib/format';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { PageHead } from '../../layout/Shell';
import { Empty, Loading } from '../../components/Common';
import { ConfirmModal } from '../../components/Modals';
import { selectCustomer } from '../../lib/customerContext';

interface AdminUser { id: number; email: string; name: string; orgId: number | null; org: string | null; role: string; status: string; userType: string | null; createdAt: string }
interface AdminOrg { id: number; name: string; plan: string; contractStatus: string; users: number; sites: number; projects: number }

const STATUS_NAME: Record<string, string> = { PENDING: '승인 대기', ACTIVE: '사용 중', DISABLED: '정지' };
const STATUS_DOT: Record<string, string> = { PENDING: 'can', ACTIVE: 'done', DISABLED: 'open' };
const CONTRACT_NAME: Record<string, string> = { NONE: '계약 없음', ACTIVE: '실행 계약 중', ENDED: '계약 종료' };
/** 첫 설정의 담당 업무(서버 저장값 → 첫 설정 화면과 같은 이름) */
const USER_TYPE_NAME: Record<string, string> = { ESG: 'ESG 담당', ENV: '환경 · 안전', PLANNING: '경영기획 · 재무', OTHER: '기타' };
/** '(으)로' 대신 앞말 받침에 맞는 조사를 붙인다(받침이 없거나 ㄹ이면 '로') */
const withRo = (word: string) => {
  const code = word.charCodeAt(word.length - 1) - 0xac00;
  const final = code >= 0 && code <= 11171 ? code % 28 : 0;
  return `${word}${final === 0 || final === 8 ? '로' : '으로'}`;
};
const ROLES: [string, string][] = [['', '전체'], ['CORP', ROLE_NAME.CORP], ['CONSULTANT', ROLE_NAME.CONSULTANT], ['ADMIN', ROLE_NAME.ADMIN]];
const has = (q: string, ...values: (string | null)[]) => !q || values.some(v => v?.toLocaleLowerCase().includes(q));

export function AdminUsers() {
  const [sp, setSp] = useSearchParams();
  const tab = sp.get('tab') === 'orgs' ? 'orgs' : 'users';
  const users = useLoad(() => api.get<AdminUser[]>('/admin/users'));
  const orgs = useLoad(() => api.get<AdminOrg[]>('/admin/orgs'));
  if (!users.data && !orgs.data) return <Loading error={users.error ?? orgs.error} />;
  const setTab = (t: 'users' | 'orgs') => setSp(p => { if (t === 'orgs') p.set('tab', 'orgs'); else p.delete('tab'); return p; }, { replace: true });
  return (
    <div className="page admin-users">
      <PageHead title="계정 관리" />
      <div className="tabs admin-tabs" role="tablist">
        <button role="tab" aria-selected={tab === 'users'} className={tab === 'users' ? 'on' : ''} onClick={() => setTab('users')}>계정 <span className="num">{users.data?.length ?? ''}</span></button>
        <button role="tab" aria-selected={tab === 'orgs'} className={tab === 'orgs' ? 'on' : ''} onClick={() => setTab('orgs')}>기업 계약 · 플랜 <span className="num">{orgs.data?.length ?? ''}</span></button>
      </div>
      {tab === 'users'
        ? <Accounts list={users.data} error={users.error} reload={() => { users.reload(); orgs.reload(); }} />
        : <Contracts list={orgs.data} error={orgs.error} reload={orgs.reload} />}
    </div>
  );
}

function Accounts({ list, error, reload }: { list: AdminUser[] | null; error: string | null; reload: () => void }) {
  const { me } = useAuth();
  const ui = useUI();
  const [role, setRole] = useState('');
  const [pendingOnly, setPendingOnly] = useState(false);
  const [query, setQuery] = useState('');
  if (!list) return <Loading error={error} />;
  const put = async (u: AdminUser, body: object, msg: string) => {
    try { await api.put(`/admin/users/${u.id}`, body); ui.toast(msg); reload(); } catch (e) { ui.fail(e); }
  };
  const ask = (title: string, body: string, ok: string, run: () => void) => ui.openModal(<ConfirmModal title={title} body={body} ok={ok} onOk={run} />);
  const changeRole = (u: AdminUser, next: string) => ask(
    `${u.name}의 역할을 바꿀까요?`,
    `${ROLE_NAME[u.role]} → ${ROLE_NAME[next]}. 메뉴와 볼 수 있는 자료가 바뀌며, 그 계정의 다음 요청부터 적용됩니다.`,
    '역할 바꾸기', () => put(u, { role: next }, `${u.name}의 역할을 ${withRo(ROLE_NAME[next])} 바꿨습니다`));
  const pending = list.filter(u => u.status === 'PENDING').length;
  const q = query.trim().toLocaleLowerCase();
  const rows = list.filter(u => (!role || u.role === role) && (!pendingOnly || u.status === 'PENDING') && has(q, u.name, u.email, u.org));
  return (
    <section className="card">
      {pending > 0 && <div className="admin-pending" role="status">
        <span>가입 승인을 기다리는 계정이 <b>{pending}명</b> 있습니다.</span>
        <button className="mini" type="button" onClick={() => setPendingOnly(v => !v)}>{pendingOnly ? '전체 계정 보기' : '승인 대기만 보기'}</button>
      </div>}
      <div className="admin-list-h">
        <div className="admin-filter" role="group" aria-label="역할로 거르기">
          {ROLES.map(([k, n]) => <button key={k} type="button" className={role === k ? 'on' : ''} aria-pressed={role === k} onClick={() => setRole(k)}>
            {n} <span className="num">{k ? list.filter(u => u.role === k).length : list.length}</span></button>)}
        </div>
        <input className="inp" type="search" value={query} onChange={e => setQuery(e.target.value)} aria-label="이름 · 이메일 · 기업으로 찾기" placeholder="이름 · 이메일 · 기업으로 찾기" />
      </div>
      {rows.length ? <table className="tbl admin-table accounts">
        <thead><tr><th>이름 · 이메일</th><th>기업</th><th>역할</th><th>상태</th><th>가입일</th><th><span className="sr-only">계정 상태 바꾸기</span></th></tr></thead>
        <tbody>{rows.map(u => {
          const mine = u.id === me?.id;
          return (
            <tr key={u.id} className={u.status === 'DISABLED' ? 'off' : ''}>
              <td><b>{u.name}</b>{mine && <small className="me">나</small>}<br /><small>{u.email}</small></td>
              <td>{u.org ?? <span className="muted">없음</span>}{u.userType && <><br /><small>{USER_TYPE_NAME[u.userType] ?? u.userType}</small></>}</td>
              <td><select className="sel role-sel" value={u.role} disabled={mine || u.status === 'PENDING'} aria-label={`${u.name} 역할`}
                data-hint={mine ? '본인의 역할은 바꿀 수 없습니다' : u.status === 'PENDING' ? '가입을 승인한 뒤 바꿀 수 있습니다' : undefined}
                onChange={e => changeRole(u, e.target.value)}>
                {Object.entries(ROLE_NAME).map(([k, n]) => <option key={k} value={k}>{n}</option>)}</select></td>
              <td><span className={`st ${STATUS_DOT[u.status] ?? ''}`}>{STATUS_NAME[u.status] ?? u.status}</span></td>
              <td><small>{u.createdAt.slice(0, 10)}</small></td>
              <td className="r nowrap">{mine ? <small className="muted">본인 계정</small> : u.status === 'ACTIVE'
                ? <button className="mini" onClick={() => ask(`${u.name} 계정을 정지할까요?`, '정지하면 이 계정으로 로그인하거나 화면을 볼 수 없습니다. 언제든 정지 해제로 되돌릴 수 있습니다.', '정지',
                    () => put(u, { status: 'DISABLED' }, `${u.name} 계정을 정지했습니다`))}>정지</button>
                : u.status === 'PENDING'
                  ? <><button className="mini" onClick={() => put(u, { status: 'ACTIVE' }, `${u.name}의 가입을 승인했습니다`)}>가입 승인</button>
                      <button className="mini" onClick={() => ask(`${u.name}의 가입 신청을 거절할까요?`, '거절한 계정은 정지 상태가 되며, 필요하면 정지 해제로 사용하게 할 수 있습니다.', '거절',
                        () => put(u, { status: 'DISABLED' }, `${u.name}의 가입 신청을 거절했습니다`))}>거절</button></>
                  : <button className="mini" onClick={() => put(u, { status: 'ACTIVE' }, `${u.name} 계정의 정지를 해제했습니다`)}>정지 해제</button>}</td>
            </tr>
          );
        })}</tbody>
      </table>
        : <Empty icon="users" title="조건에 맞는 계정이 없습니다" action={<button className="ghost sm" type="button" onClick={() => { setRole(''); setPendingOnly(false); setQuery(''); }}>전체 보기</button>} />}
    </section>
  );
}

function Contracts({ list, error, reload }: { list: AdminOrg[] | null; error: string | null; reload: () => void }) {
  const ui = useUI();
  const [query, setQuery] = useState('');
  if (!list) return <Loading error={error} />;
  const put = async (o: AdminOrg, body: object, msg: string) => {
    try { await api.put(`/admin/orgs/${o.id}`, body); ui.toast(msg); reload(); } catch (e) { ui.fail(e); }
  };
  const q = query.trim().toLocaleLowerCase();
  const rows = list.filter(o => has(q, o.name));
  return (
    <section className="card">
      <p className="admin-note">실행 계약 중인 기업만 고객 프로젝트와 모니터링을 쓸 수 있습니다. 플랜은 서비스 설정에서 열람 제한을 켰을 때만 적용됩니다.</p>
      <div className="admin-list-h">
        <span className="admin-count">기업 <b className="num">{rows.length}</b>곳</span>
        <input className="inp" type="search" value={query} onChange={e => setQuery(e.target.value)} aria-label="기업 이름으로 찾기" placeholder="기업 이름으로 찾기" />
      </div>
      {rows.length ? <table className="tbl admin-table">
        <thead><tr><th>기업</th><th className="r">계정</th><th className="r">사업장</th><th className="r">고객 프로젝트</th><th>실행 계약</th><th>플랜</th><th><span className="sr-only">기업 화면</span></th></tr></thead>
        <tbody>{rows.map(o => (
          <tr key={o.id}>
            <td><b>{o.name}</b></td>
            <td className="num r">{o.users}명</td><td className="num r">{o.sites}곳</td><td className="num r">{o.projects}건</td>
            <td><select className="sel" value={o.contractStatus} aria-label={`${o.name} 실행 계약`}
              onChange={e => put(o, { contractStatus: e.target.value }, `${o.name}의 실행 계약 상태를 ${withRo(CONTRACT_NAME[e.target.value])} 바꿨습니다`)}>
              {Object.entries(CONTRACT_NAME).map(([k, n]) => <option key={k} value={k}>{n}</option>)}</select></td>
            <td><select className="sel" value={o.plan} aria-label={`${o.name} 플랜`}
              onChange={e => put(o, { plan: e.target.value }, `${o.name}의 플랜을 ${e.target.value === 'PRO' ? '유료' : '무료'}로 바꿨습니다`)}>
              <option value="FREE">무료</option><option value="PRO">유료</option></select></td>
            <td className="r"><Link className="row-open" to={`/map?${selectCustomer(new URLSearchParams(), o.id)}`} aria-label={`${o.name} 기업 화면 보기`}
              data-hint="이 기업 담당자의 화면을 보기 전용으로 엽니다">기업 화면</Link></td>
          </tr>))}</tbody>
      </table> : <Empty icon="users" title={`'${query.trim()}'에 맞는 기업이 없습니다`} />}
    </section>
  );
}
