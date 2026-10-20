// 로그인 · 회원가입 화면. /login 과 /signup 을 위쪽 탭으로 오간다.
// 가입하면 바로 기업 담당자로 로그인되고, 첫 설정(/welcome)으로 간다.

import { useState, type FormEvent, type ReactNode } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router';
import { PASSWORD_MIN_LENGTH, USE_MOCK, type SignupRequest } from '../lib/api';
import { useAuth } from '../lib/auth';
import { MOCK_ACCOUNTS } from '../lib/mockApi';
import { pathAfterLogin, ROLE_NAME } from '../lib/roles';
import { usePageTitle } from './usePageTitle';

type Mode = 'login' | 'signup';

export function Login() {
  const location = useLocation();
  const mode: Mode = location.pathname === '/signup' ? 'signup' : 'login';
  usePageTitle(mode === 'signup' ? '회원가입' : '로그인');
  const { me, checked } = useAuth();
  const from = (location.state as { from?: string } | null)?.from;

  if (!checked) return null;
  if (me) return <Navigate to={pathAfterLogin(me, from)} replace />;

  return (
    <div className="login">
      <div className="login-card">
        <h1 className="login-brand">Terre</h1>
        <nav className="login-tabs" aria-label="로그인 · 회원가입">
          <Link to="/login" state={location.state} replace aria-current={mode === 'login' ? 'page' : undefined}>
            로그인
          </Link>
          <Link to="/signup" state={location.state} replace aria-current={mode === 'signup' ? 'page' : undefined}>
            회원가입
          </Link>
        </nav>
        {mode === 'login' ? <LoginForm from={from} /> : <SignupForm from={from} />}
      </div>
    </div>
  );
}

function LoginForm({ from }: { from?: string }) {
  const { login } = useAuth();
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (mail: string, pw: string) => {
    setBusy(true);
    setError(null);
    try {
      const m = await login(mail, pw);
      navigate(pathAfterLogin(m, from), { replace: true });
    } catch (e) {
      setError((e as Error).message);
      setBusy(false);
    }
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    submit(email.trim(), password);
  };

  return (
    <form className="login-form" onSubmit={onSubmit} noValidate>
      <FormError message={error} />
      <Field label="이메일">
        <input type="email" autoComplete="username" required value={email} onChange={e => setEmail(e.target.value)} />
      </Field>
      <Field label="비밀번호">
        <input type="password" autoComplete="current-password" required value={password} onChange={e => setPassword(e.target.value)} />
      </Field>
      <button type="submit" className="btn primary" disabled={busy || !email.trim() || !password}>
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
  );
}

interface SignupFields {
  email: string;
  password: string;
  passwordConfirm: string;
  name: string;
  orgName: string;
  agreedTerms: boolean;
}

type SignupErrors = Partial<Record<keyof SignupFields, string>>;

const EMPTY: SignupFields = { email: '', password: '', passwordConfirm: '', name: '', orgName: '', agreedTerms: false };
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function validateSignup(f: SignupFields): SignupErrors {
  const errors: SignupErrors = {};
  if (!f.email.trim()) errors.email = '이메일을 적어 주세요.';
  else if (!EMAIL_RE.test(f.email.trim())) errors.email = '이메일 형식이 맞지 않습니다.';
  if (f.password.length < PASSWORD_MIN_LENGTH) errors.password = `${PASSWORD_MIN_LENGTH}자 이상으로 정해 주세요.`;
  if (!f.passwordConfirm) errors.passwordConfirm = '비밀번호를 한 번 더 적어 주세요.';
  else if (f.passwordConfirm !== f.password) errors.passwordConfirm = '비밀번호가 서로 다릅니다.';
  if (!f.name.trim()) errors.name = '이름을 적어 주세요.';
  if (!f.orgName.trim()) errors.orgName = '회사 이름을 적어 주세요.';
  if (!f.agreedTerms) errors.agreedTerms = '약관에 동의해야 가입할 수 있습니다.';
  return errors;
}

function SignupForm({ from }: { from?: string }) {
  const { signup } = useAuth();
  const navigate = useNavigate();
  const [form, setForm] = useState<SignupFields>(EMPTY);
  // 한 번 가입을 눌러 본 뒤부터 칸마다 바로 검사 결과를 보여 준다
  const [tried, setTried] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const errors = tried ? validateSignup(form) : {};

  const set = <K extends keyof SignupFields>(key: K, value: SignupFields[K]) => setForm(f => ({ ...f, [key]: value }));

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setTried(true);
    if (Object.keys(validateSignup(form)).length > 0) return;
    setBusy(true);
    setError(null);
    const req: SignupRequest = {
      email: form.email.trim(),
      password: form.password,
      name: form.name.trim(),
      orgName: form.orgName.trim(),
      agreedTerms: form.agreedTerms,
    };
    try {
      const m = await signup(req);
      navigate(pathAfterLogin(m, from), { replace: true });
    } catch (err) {
      setError((err as Error).message);
      setBusy(false);
    }
  };

  return (
    <form className="login-form" onSubmit={onSubmit} noValidate>
      <FormError message={error} />
      <Field label="이메일" error={errors.email}>
        <input type="email" autoComplete="email" value={form.email} onChange={e => set('email', e.target.value)} />
      </Field>
      <Field label="비밀번호" hint={`${PASSWORD_MIN_LENGTH}자 이상`} error={errors.password}>
        <input type="password" autoComplete="new-password" value={form.password} onChange={e => set('password', e.target.value)} />
      </Field>
      <Field label="비밀번호 확인" error={errors.passwordConfirm}>
        <input
          type="password"
          autoComplete="new-password"
          value={form.passwordConfirm}
          onChange={e => set('passwordConfirm', e.target.value)}
        />
      </Field>
      <Field label="이름" error={errors.name}>
        <input type="text" autoComplete="name" value={form.name} onChange={e => set('name', e.target.value)} />
      </Field>
      <Field label="회사 이름" error={errors.orgName}>
        <input type="text" autoComplete="organization" value={form.orgName} onChange={e => set('orgName', e.target.value)} />
      </Field>
      <div className="field">
        <label className="check">
          <input type="checkbox" checked={form.agreedTerms} onChange={e => set('agreedTerms', e.target.checked)} />
          <span>
            <Link to="/terms" target="_blank" rel="noopener">
              이용약관
            </Link>
            과{' '}
            <Link to="/privacy" target="_blank" rel="noopener">
              개인정보 처리방침
            </Link>
            에 동의합니다.
          </span>
        </label>
        {errors.agreedTerms && <small className="field-error">{errors.agreedTerms}</small>}
      </div>
      <button type="submit" className="btn primary" disabled={busy}>
        {busy ? '가입하는 중…' : '가입하기'}
      </button>
    </form>
  );
}

function Field({ label, hint, error, children }: { label: string; hint?: string; error?: string; children: ReactNode }) {
  return (
    <label className={`field${error ? ' invalid' : ''}`}>
      <span className="field-label">
        {label}
        {hint && <small>{hint}</small>}
      </span>
      {children}
      {error && <small className="field-error">{error}</small>}
    </label>
  );
}

function FormError({ message }: { message: string | null }) {
  if (!message) return null;
  return (
    <p className="form-error" role="alert">
      {message}
    </p>
  );
}
