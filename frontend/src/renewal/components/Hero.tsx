// 화면 맨 위의 답: 큰 숫자 한 개 + 한 문장 + 짧은 근거. 숫자는 처음에 0 에서 올라가고, 값이 바뀌면 보이던 값에서 새 값으로 움직인다
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useReducedMotion } from '../lib/useReducedMotion';

/** 숫자가 보이던 값(처음에는 0)에서 value 까지 움직인다(움직임을 줄이는 설정이면 바로 보여 준다) */
export function CountUp({ value, decimals = 0 }: { value: number; decimals?: number }) {
  const reducedMotion = useReducedMotion();
  const [shown, setShown] = useState(() => reducedMotion ? value : 0);
  const raf = useRef(0);
  const current = useRef(0);
  useEffect(() => {
    if (reducedMotion) { current.current = value; return; }
    const from = current.current, t0 = performance.now(), dur = 800;
    const step = (now: number) => {
      const t = Math.min(1, (now - t0) / dur);
      current.current = from + (value - from) * (1 - Math.pow(1 - t, 3));
      setShown(current.current);
      if (t < 1) raf.current = requestAnimationFrame(step);
    };
    raf.current = requestAnimationFrame(step);
    return () => cancelAnimationFrame(raf.current);
  }, [value, reducedMotion]);
  return <>{(reducedMotion ? value : shown).toFixed(decimals)}</>;
}

export type HeroTone = 'warn' | 'good' | 'plain';

/** 큰 숫자(big) · 단위(unit) · 한 문장(say) · 덧붙임(sub). big 이 글자면 그대로 보여 준다 */
export function Hero({ big, unit, say, sub, tone = 'plain', children }: {
  big: number | string; unit?: string; say: ReactNode; sub?: ReactNode; tone?: HeroTone; children?: ReactNode;
}) {
  const dec = typeof big === 'number' && !Number.isInteger(big) ? 1 : 0;
  return (
    <div className={`hero tone-${tone}`}>
      <div className="hero-big"><span>{typeof big === 'number' ? <CountUp value={big} decimals={dec} /> : big}</span>{unit && <small>{unit}</small>}</div>
      <p className="hero-say">{say}</p>
      {sub && <p className="hero-sub">{sub}</p>}
      {children}
    </div>
  );
}

/** 수준을 점 막대로: ●●●○○ 와 이름. n 은 채울 점 수(0 이면 이름만), max 는 전체 점 수 */
export function Meter({ n, max, label, tone }: { n: number; max: 3 | 5; label: ReactNode; tone?: 'warn' | 'good' }) {
  return (
    <span className={`meter ${tone ?? ''}`}>
      {n > 0 && <span className="dots" aria-hidden="true">{Array.from({ length: max }, (_, i) => <i key={i} className={i < n ? 'on' : ''} />)}</span>}
      <span className="ml">{label}</span>
    </span>
  );
}

/** 그룹별 수를 한 줄 막대로(크기 비교만, 순위가 아님) */
export function SplitBar({ parts }: { parts: { label: string; n: number; cls: string }[] }) {
  const total = parts.reduce((a, p) => a + p.n, 0);
  const [on, setOn] = useState(false);
  useEffect(() => { const id = requestAnimationFrame(() => setOn(true)); return () => cancelAnimationFrame(id); }, []);
  if (!total) return null;
  return (
    <>
      <div className="split" aria-hidden="true">{parts.filter(p => p.n).map(p => <i key={p.cls} className={p.cls} style={{ width: on ? `${(p.n / total) * 100}%` : 0 }} />)}</div>
      <div className="split-legend">{parts.map(p => <span key={p.cls}><i className={p.cls} />{p.label} <b className="num">{p.n}</b></span>)}</div>
    </>
  );
}
