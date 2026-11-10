// 첫 설정(온보딩, 기능명세 3행): 가입 직후 한 번, 사용자 유형과 공시 기준을 고른다. 건너뛸 수 있다.

import { canSaveFrameworks, frameworkChoices } from '../lib/frameworkChoice';
import { useState } from 'react';
import { Navigate, useNavigate } from 'react-router';
import { api, getMeta, type Framework, type Me } from '../lib/api';
import { entryOf, useAuth } from '../lib/auth';
import { byFw, fwShort } from '../lib/format';
import { useLoad } from '../lib/useLoad';
import { useUI } from '../lib/ui';

export function Welcome() {
  const { me, setMe } = useAuth();
  const ui = useUI();
  const nav = useNavigate();
  const fws = useLoad(() => api.get<Framework[]>('/frameworks'));
  const meta = useLoad(getMeta);
  const [type, setType] = useState<string | null>(me?.userType ?? null);
  const [pick, setPick] = useState<Set<string>>(new Set(me?.frameworks ?? []));
  const [busy, setBusy] = useState(false);
  if (me && (me.role !== 'CORP' || me.onboarded)) return <Navigate to={entryOf(me)} replace />;
  const finish = async (skip: boolean) => {
    setBusy(true);
    try {
      const m = await api.put<Me>('/me/onboarding', { userType: skip ? null : type, frameworkCodes: skip ? [] : [...pick].sort(byFw), skipped: skip });
      setMe(m);
      nav(entryOf(m), { replace: true });
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return (
    <div className="ovl"><div className="onb-card">
      <div className="eyebrow">처음 설정</div>
      <h3>담당 업무와 공시 기준을 선택하세요</h3>
      <p className="s">선택한 공시 기준별로 근거 준비 현황을 확인할 수 있습니다. 건너뛰면 모든 공시 기준을 표시합니다.
        {me?.status === 'PENDING' && ' 첫 설정 후 관리자 승인을 기다립니다.'}</p>
      <div className="field"><div className="fl">담당 업무 <small>선택</small></div>
        <div className="toggles">{(meta.data?.userTypes ?? []).map(t => (
          <button key={t} className={`ck ${type === t ? 'on' : ''}`} onClick={() => setType(type === t ? null : t)}>{t}</button>
        ))}</div></div>
      <div className="field"><div className="fl">공시 기준 <small>하나 이상 선택, 복수 선택 가능</small></div>
        <div className="fwo">{frameworkChoices(fws.data ?? [], me?.frameworks ?? []).shown.sort((a, b) => byFw(a.code, b.code)).map(f => (
          <button key={f.code} className={pick.has(f.code) ? 'on' : ''} onClick={() => setPick(p => { const n = new Set(p); if (n.has(f.code)) n.delete(f.code); else n.add(f.code); return n; })}>
            <span className="bx" /><span><b>{f.name}</b><small>{fwShort(f.code)} {f.version}</small></span>
          </button>
        ))}</div></div>
      <div className="btns">
        <button className="ghost" disabled={busy} onClick={() => finish(true)}>건너뛰기</button>
        <button className="primary" disabled={busy || !canSaveFrameworks(fws.data ?? [], pick)} data-hint={!canSaveFrameworks(fws.data ?? [], pick) ? '근거항목이 있는 공시 기준을 하나 이상 선택하세요' : undefined}
          onClick={() => finish(false)}>{me?.status === 'PENDING' ? '설정 저장' : '시작하기'}</button>
      </div>
    </div></div>
  );
}

/** 승인 대기 동안에는 회사 자료 화면을 열지 않고 신청 상태만 확인한다. */
export function PendingApproval() {
  const { me, refresh, logout } = useAuth();
  const ui = useUI();
  const nav = useNavigate();
  const [busy, setBusy] = useState(false);
  if (me && (me.status !== 'PENDING' || !me.onboarded)) return <Navigate to={entryOf(me)} replace />;
  const check = async () => {
    setBusy(true);
    try {
      const updated = await refresh();
      if (updated?.status === 'PENDING') ui.toast('아직 승인 대기 중입니다');
      else nav(updated ? entryOf(updated) : '/login', { replace: true });
    } finally { setBusy(false); }
  };
  return (
    <div className="ovl"><div className="onb-card">
      <div className="eyebrow">가입 신청 접수</div>
      <h3>관리자 승인을 기다리고 있습니다</h3>
      <p className="s">{me?.org.name} · {me?.name} 님의 신청과 첫 설정이 저장되었습니다.
        승인이 완료되면 사업장을 등록하고 진단·액션·보고서를 이용할 수 있습니다.</p>
      <p className="note">신청 계정: {me?.email}<br />승인 상태 확인 버튼을 누르거나 다시 로그인하면 승인 여부를 확인할 수 있습니다.</p>
      <div className="btns">
        <button className="ghost" disabled={busy} onClick={async () => { try { await logout(); nav('/login', { replace: true }); } catch (e) { ui.fail(e); } }}>로그아웃</button>
        <button className="primary" disabled={busy} onClick={check}>{busy ? '확인 중…' : '승인 상태 확인'}</button>
      </div>
    </div></div>
  );
}
