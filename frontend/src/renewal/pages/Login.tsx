// 로그인 · 회원가입. 계정 상태에 따른 이후 경로는 서버 응답과 첫 설정에서 정한다.

import { useState } from 'react';
import { Link, Navigate, useNavigate } from 'react-router';
import { api, ApiError, type Me } from '../lib/api';
import { entryOf, useAuth } from '../lib/auth';
import { Logo } from '../lib/format';
import { useUI } from '../lib/ui';

export function Login({ signup = false }: { signup?: boolean }) {
  const { me, login, setMe } = useAuth();
  const ui = useUI();
  const nav = useNavigate();
  const [email, setEmail] = useState('');
  const [pw, setPw] = useState('');
  const [su, setSu] = useState({ company: '', name: '', email: '', password: '', agree: false });
  const [busy, setBusy] = useState(false);
  if (me) return <Navigate to={entryOf(me)} replace />;
  const doLogin = async () => {
    if (busy) return;
    setBusy(true);
    try {
      const m = await login(email.trim(), pw);
      nav(entryOf(m), { replace: true });
    } catch (e) { ui.toast(e instanceof ApiError ? e.message : '로그인하지 못했습니다'); } finally { setBusy(false); }
  };
  const doSignup = async () => {
    if (busy) return;
    if (!su.company.trim() || !su.name.trim()) return ui.toast('회사명과 이름을 입력하세요');
    if (!su.email.includes('@')) return ui.toast('이메일 주소를 확인하세요');
    if (su.password.length < 8) return ui.toast('비밀번호를 8자 이상 입력하세요');
    if (new TextEncoder().encode(su.password).length > 72) return ui.toast('비밀번호는 최대 72바이트입니다. 영문만 사용하면 72자, 한글만 사용하면 24자까지 입력할 수 있습니다');
    if (!su.agree) return ui.toast('이용약관과 개인정보 처리방침에 동의하세요');
    setBusy(true);
    try {
      await api.post('/auth/signup', { orgName: su.company.trim(), name: su.name.trim(), email: su.email.trim(), password: su.password, agreedTerms: su.agree });
      const m = await api.get<Me>('/me');
      setMe(m);
      nav('/welcome', { replace: true });
    } catch (e) { ui.toast(e instanceof ApiError ? e.message : '가입하지 못했습니다'); } finally { setBusy(false); }
  };
  const set = (k: keyof typeof su, v: string | boolean) => setSu(x => ({ ...x, [k]: v }));
  return (
    <div id="auth" className="ovl">
      <div className="auth-wrap">
        <div className="auth-side">
          <div className="brand"><Logo size={30} inverse /><b>Terre</b></div>
          <div><h2>자연자본 공시,<br />지도에서 시작하세요</h2>
            <ul className="feat">
              <li><b>지역 자연 현황</b><span>읍면동의 면적과 고도, 보호지역 및 보호종 정보 확인</span></li>
              <li><b>업종 기반 자연 압력 진단</b><span>업종과 사업장 위치를 바탕으로 잠재 압력과 확인할 이슈 파악</span></li>
              <li><b>보전·복원 활동 추천</b><span>이슈에 연결된 활동의 완화 위계, 난이도와 기대효과 확인</span></li>
              <li><b>공시 대응 보고서</b><span>공시 기준별 근거 준비 현황 확인 및 PDF·Excel 내려받기</span></li>
            </ul>
            <div className="fw-chips"><span>TNFD</span><span>GRI 101</span><span>ESRS E4</span><span>CDSB</span></div>
          </div>
          <div className="auth-foot">
            <small>공공 데이터(통계청 SGIS · 브이월드 · 국립공원공단 · 국립생물자원관) 기반 · © 2026 Terre
              <span className="auth-links"><Link to="/terms">이용약관</Link><Link to="/privacy"><b>개인정보 처리방침</b></Link></span></small>
          </div>
          <svg className="deco" viewBox="0 0 560 560" aria-hidden="true"><g fill="none" stroke="#fff" strokeWidth="1.5" strokeDasharray="6 6"><circle cx="280" cy="280" r="90" /><circle cx="280" cy="280" r="170" /><circle cx="280" cy="280" r="250" /></g><circle cx="280" cy="280" r="14" fill="#fff" /></svg>
        </div>
        <div className="auth-main">
          {!signup ? <div className="auth-card" onKeyDown={e => { if (e.key === 'Enter') doLogin(); }}>
            <h3>로그인</h3>
            <div className="field"><label htmlFor="lgMail">이메일</label><input className="inp" id="lgMail" type="email" value={email} onChange={e => setEmail(e.target.value)} autoComplete="username" /></div>
            <div className="field"><label htmlFor="lgPw">비밀번호</label><input className="inp" id="lgPw" type="password" value={pw} onChange={e => setPw(e.target.value)} autoComplete="current-password" /></div>
            <button className="primary" disabled={busy} onClick={doLogin}>로그인</button>
            <div className="auth-alt"><span>계정이 없나요? <Link to="/signup">회원가입</Link></span></div>
          </div> : <div className="auth-card" onKeyDown={e => { if (e.key === 'Enter') doSignup(); }}>
            <h3>회원가입</h3><p className="s">기업 담당자 계정을 만듭니다. 가입 후 담당 업무와 공시 기준을 선택할 수 있습니다.</p>
            <div className="field"><label htmlFor="suCo">회사명</label><input className="inp" id="suCo" placeholder="회사 이름" value={su.company} onChange={e => set('company', e.target.value)} /></div>
            <div className="field"><label htmlFor="suName">이름</label><input className="inp" id="suName" placeholder="이름" value={su.name} onChange={e => set('name', e.target.value)} /></div>
            <div className="field"><label htmlFor="suMail">이메일</label><input className="inp" id="suMail" type="email" placeholder="name@company.com" value={su.email} onChange={e => set('email', e.target.value)} autoComplete="username" /></div>
            <div className="field"><label htmlFor="suPw">비밀번호 <small>8자 이상, 최대 72바이트(영문 72자 또는 한글 24자)</small></label><input className="inp" id="suPw" type="password" value={su.password} onChange={e => set('password', e.target.value)} autoComplete="new-password" /></div>
            <label className="chk"><input type="checkbox" aria-label="이용약관과 개인정보 처리방침에 동의" checked={su.agree} onChange={e => set('agree', e.target.checked)} />
              <span><Link to="/terms" target="_blank">이용약관</Link>과 <Link to="/privacy" target="_blank">개인정보 처리방침</Link>에 동의합니다</span></label>
            <button className="primary" disabled={busy} onClick={doSignup}>가입하기</button>
            <div className="auth-alt"><span>이미 계정이 있나요? <Link to="/login">로그인</Link></span></div>
          </div>}
        </div>
      </div>
    </div>
  );
}
