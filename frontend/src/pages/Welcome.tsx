// 첫 설정(/welcome). 가입한 기업 담당자가 처음 한 번 사용자 유형과 공시 기준을 고른다.
// 저장해도, 건너뛰어도 다시 나오지 않는다. 선택지는 받은 목록을 그리기만 한다.

import { useEffect, useState } from 'react';
import { Navigate, useNavigate } from 'react-router';
import { referenceApi, USER_TYPE_OPTIONS, type Framework } from '../lib/api';
import { useAuth } from '../lib/auth';
import { HOME_PATH, needsOnboarding } from '../lib/roles';
import { usePageTitle } from './usePageTitle';

export function Welcome() {
  usePageTitle('첫 설정');
  const { me, saveOnboarding, logout } = useAuth();
  const navigate = useNavigate();
  const [frameworks, setFrameworks] = useState<Framework[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [userType, setUserType] = useState<string | null>(null);
  const [codes, setCodes] = useState<string[]>([]);
  const [tried, setTried] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    referenceApi
      .frameworks()
      .then(setFrameworks)
      .catch((e: Error) => setLoadError(e.message));
  }, []);

  if (!me) return null;
  if (!needsOnboarding(me)) return <Navigate to={HOME_PATH[me.role]} replace />;

  const home = HOME_PATH[me.role];
  const userTypeMissing = tried && !userType;
  const codesMissing = tried && codes.length === 0;

  const toggle = (code: string) => setCodes(cs => (cs.includes(code) ? cs.filter(c => c !== code) : [...cs, code]));

  const send = async (skipped: boolean) => {
    setBusy(true);
    setError(null);
    try {
      await saveOnboarding(skipped ? { userType: null, frameworkCodes: [], skipped: true } : { userType, frameworkCodes: codes, skipped: false });
      navigate(home, { replace: true });
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };

  const onSave = () => {
    setTried(true);
    if (!userType || codes.length === 0) return;
    send(false);
  };

  return (
    <div className="login">
      <div className="login-card welcome-card">
        <div>
          <h1 className="page-title">반갑습니다, {me.name}님</h1>
          <p className="page-desc">하시는 일과 따를 공시 기준을 알려 주시면 그에 맞춰 보여 드립니다. 나중에 설정에서 바꿀 수 있습니다.</p>
        </div>
        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}

        <fieldset className="choice">
          <legend>어떤 일을 하십니까?</legend>
          <div className="choice-list">
            {USER_TYPE_OPTIONS.map(o => (
              <label key={o.value} className={`choice-item${userType === o.value ? ' on' : ''}`}>
                <input type="radio" name="userType" value={o.value} checked={userType === o.value} onChange={() => setUserType(o.value)} />
                <b>{o.label}</b>
                <small>{o.desc}</small>
              </label>
            ))}
          </div>
          {userTypeMissing && <small className="field-error">하나를 골라 주세요.</small>}
        </fieldset>

        <fieldset className="choice">
          <legend>
            따를 공시 기준 <small>여러 개 고를 수 있습니다</small>
          </legend>
          {loadError && <p className="form-error">{loadError}</p>}
          {!loadError && !frameworks && <p className="page-desc">불러오는 중…</p>}
          {frameworks && (
            <div className="choice-list">
              {frameworks.map(f => (
                <label key={f.code} className={`choice-item${codes.includes(f.code) ? ' on' : ''}`}>
                  <input type="checkbox" value={f.code} checked={codes.includes(f.code)} onChange={() => toggle(f.code)} />
                  <b>{f.name}</b>
                </label>
              ))}
            </div>
          )}
          {codesMissing && <small className="field-error">하나 이상 골라 주세요.</small>}
        </fieldset>

        <div className="welcome-actions">
          <button type="button" className="btn primary" disabled={busy || !frameworks} onClick={onSave}>
            {busy ? '저장하는 중…' : '저장하고 시작하기'}
          </button>
          <button type="button" className="btn" disabled={busy} onClick={() => send(true)}>
            건너뛰기
          </button>
        </div>
        <button type="button" className="text-btn" onClick={() => logout()}>
          다른 계정으로 로그인
        </button>
      </div>
    </div>
  );
}
