// 관리자: 계정 관리(기능명세 32행). 가입자 목록, 컨설턴트 권한 부여 · 회수(역할), 계정 정지,
// 기업의 실행 계약 상태(모니터링 · 고객 프로젝트 접근용)와 플랜(열람 제한을 켰을 때 적용)

import { useState } from 'react';
import { Link } from 'react-router';
import { api } from '../../lib/api';
import { useAuth } from '../../lib/auth';
import { ROLE_NAME } from '../../lib/format';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { PageHead } from '../../layout/Shell';
import { Loading } from '../../components/Common';

interface AdminUser { id: number; email: string; name: string; orgId: number | null; org: string | null; role: string; status: string; userType: string | null; createdAt: string }
interface AdminOrg { id: number; name: string; plan: string; contractStatus: string; users: number; sites: number; projects: number }

const STATUS_NAME: Record<string, string> = { PENDING: '승인 대기', ACTIVE: '사용 중', DISABLED: '정지' };
const CONTRACT_NAME: Record<string, string> = { NONE: '계약 없음', ACTIVE: '실행 계약 중', ENDED: '계약 종료' };

export function AdminUsers() {
  const { me } = useAuth();
  const ui = useUI();
  const [role, setRole] = useState('');
  const users = useLoad(() => api.get<AdminUser[]>(`/admin/users${role ? `?role=${role}` : ''}`), [role]);
  const orgs = useLoad(() => api.get<AdminOrg[]>('/admin/orgs'));
  const putUser = async (u: AdminUser, body: object, msg: string) => {
    try { await api.put(`/admin/users/${u.id}`, body); ui.toast(msg); users.reload(); orgs.reload(); } catch (e) { ui.fail(e); }
  };
  const putOrg = async (o: AdminOrg, body: object, msg: string) => {
    try { await api.put(`/admin/orgs/${o.id}`, body); ui.toast(msg); orgs.reload(); } catch (e) { ui.fail(e); }
  };
  if (!users.data && !orgs.data) return <Loading error={users.error ?? orgs.error} />;
  return (
    <div className="page">
      <PageHead title="계정 관리" desc="계정의 역할과 사용 상태를 관리합니다. 변경사항은 해당 계정의 다음 요청부터 적용됩니다." />
      <section className="card">
        <div className="card-h"><h2>계정 <small>· {users.data?.length ?? 0}명</small></h2>
          <div className="tabs">{[['', '전체'], ['CORP', '기업 담당자'], ['CONSULTANT', '컨설턴트'], ['ADMIN', '시스템 관리자']].map(([k, n]) => (
            <button key={k} className={role === k ? 'on' : ''} onClick={() => setRole(k)}>{n}</button>))}</div></div>
        <table className="tbl"><thead><tr><th>이름 / 이메일</th><th>기업</th><th>담당 업무</th><th>역할</th><th>상태</th><th>가입일</th><th /></tr></thead><tbody>
          {(users.data ?? []).map(u => {
            const mine = u.id === me?.id;
            return (
              <tr key={u.id}>
                <td><b>{u.name}</b><br /><small>{u.email}</small></td>
                <td>{u.org ?? <span className="muted">없음</span>}</td>
                <td><small>{u.userType ?? '-'}</small></td>
                <td><select className="sel" value={u.role} disabled={mine || u.status === 'PENDING'} aria-label={`${u.name} 역할`}
                  onChange={e => putUser(u, { role: e.target.value }, `${u.name}의 역할을 변경했습니다: ${ROLE_NAME[e.target.value]}`)}>
                  {Object.entries(ROLE_NAME).map(([k, n]) => <option key={k} value={k}>{n}</option>)}</select></td>
                <td><span className={`st ${u.status === 'ACTIVE' ? 'done' : 'corp'}`}>{STATUS_NAME[u.status] ?? u.status}</span></td>
                <td><small>{u.createdAt.slice(0, 10)}</small></td>
                <td className="nowrap">{!mine && (u.status === 'ACTIVE'
                  ? <button className="mini" onClick={() => putUser(u, { status: 'DISABLED' }, `${u.name} 계정을 정지했습니다`)}>정지</button>
                  : u.status === 'PENDING'
                    ? <><button className="mini" onClick={() => putUser(u, { status: 'ACTIVE' }, `${u.name}의 가입을 승인했습니다`)}>가입 승인</button>
                        <button className="mini" onClick={() => putUser(u, { status: 'DISABLED' }, `${u.name}의 가입 신청을 거절했습니다`)}>거절</button></>
                    : <button className="mini" onClick={() => putUser(u, { status: 'ACTIVE' }, `${u.name} 계정의 정지를 해제했습니다`)}>정지 해제</button>)}</td>
              </tr>
            );
          })}
        </tbody></table>
      </section>
      <section className="card">
        <div className="card-h"><h2>기업별 계약 및 플랜</h2></div>
        <p className="note" style={{ marginTop: 0 }}>실행 계약 중인 기업만 컨설턴트가 고객 프로젝트를 만들고 모니터링할 수 있습니다. 기본은 전체 무료이며, 서비스 설정에서 열람 제한을 켠 경우에만 기업 플랜에 따라 이용 범위가 달라집니다.</p>
        <table className="tbl"><thead><tr><th>기업</th><th className="r">계정</th><th className="r">사업장</th><th className="r">고객 프로젝트</th><th>실행 계약</th><th>플랜</th><th>기업 업무</th></tr></thead><tbody>
          {(orgs.data ?? []).map(o => (
            <tr key={o.id}>
              <td><b>{o.name}</b></td>
              <td className="num r">{o.users}명</td><td className="num r">{o.sites}곳</td><td className="num r">{o.projects}건</td>
              <td><select className="sel" value={o.contractStatus} aria-label={`${o.name} 실행 계약`}
                onChange={e => putOrg(o, { contractStatus: e.target.value }, `${o.name}의 실행 계약 상태를 변경했습니다: ${CONTRACT_NAME[e.target.value]}`)}>
                {Object.entries(CONTRACT_NAME).map(([k, n]) => <option key={k} value={k}>{n}</option>)}</select></td>
              <td><select className="sel" value={o.plan} aria-label={`${o.name} 플랜`}
                onChange={e => putOrg(o, { plan: e.target.value }, `${o.name}의 플랜을 ${e.target.value === 'PRO' ? '유료' : '무료'}로 변경했습니다`)}>
                <option value="FREE">무료</option><option value="PRO">유료</option></select></td>
              <td><Link className="mini" to={`/map?org=${o.id}`}>기업 화면 보기</Link></td>
            </tr>))}
        </tbody></table>
      </section>
    </div>
  );
}
