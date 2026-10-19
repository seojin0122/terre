// 로그인 화면(최소 형태). 가입 · 비밀번호 찾기 등 진짜 화면은 #39 에서 만든다.

import { useState, type FormEvent } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router';
import { USE_MOCK } from '../lib/api';
import { useAuth } from '../lib/auth';
import { MOCK_ACCOUNTS } from '../lib/mockApi';
import { HOME_PATH, ROLE_NAME } from '../lib/roles';
import { usePageTitle } from './usePageTitle';

export function Login() {
  usePageTitle('로그인');
  const { me, checked, login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from;
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  if (!checked) return null;
  if (me) return <Navigate to={from ?? HOME_PATH[me.role]} replace />;

  const submit = async (mail: string, pw: string) => {
    setBusy(true);
    setError(null);
    try {
      const m = await login(mail, pw);
      navigate(from ?? HOME_PATH[m.role], { replace: true });
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    submit(email, password);
  };

  return (
    <div className="login">
      <form className="login-card" onSubmit={onSubmit}>
        <h1 className="login-brand">Terre</h1>
        <label>
          이메일
          <input type="email" autoComplete="username" required value={email} onChange={e => setEmail(e.target.value)} />
        </label>
        <label>
          비밀번호
          <input
            type="password"
            autoComplete="current-password"
            required
            value={password}
            onChange={e => setPassword(e.target.value)}
          />
        </label>
        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" className="btn primary" disabled={busy}>
          {busy ? '로그인 중…' : '로그인'}
        </button>

        {USE_MOCK && (
          <div className="mock-login">
            <small>개발용 가짜 API · 역할을 골라 들어가기</small>
            {MOCK_ACCOUNTS.map(a => (
              <button key={a.email} type="button" className="btn" disabled={busy} onClick={() => submit(a.email, 'mock')}>
                {ROLE_NAME[a.role]} ({a.name})
              </button>
            ))}
          </div>
        )}
      </form>
    </div>
  );
}
