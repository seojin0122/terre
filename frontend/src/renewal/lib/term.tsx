// 설명 말풍선. 브라우저 기본 툴팁(title) 대신 앱 글꼴의 같은 카드로 보여 준다.
// · Term: 용어 풀이 ?. 올리면 뜨고, 누르면 고정, 다시 누르거나 바깥을 누르거나 Esc 로 닫는다. 키보드 · 터치로도 연다.
// · HintLayer: data-hint 속성이 있는 요소에 같은 카드를 띄운다. 지도 마커처럼 React 밖에서 만든 요소에도 쓰인다.
//     data-hint        내용(필수)        data-hint-title  굵은 제목
//     data-hint-pin    누르면 고정(스스로 동작이 없는 글자에)    data-hint-clip   글자가 잘렸을 때만
//     data-hint-side   옆에 놓기(세로 메뉴 · 목록에서 다음 칸을 가리지 않게)
// 패널 스크롤에 잘리지 않게 body 에 그린다.

import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState, type ReactNode, type Ref, type RefObject } from 'react';
import { createPortal } from 'react-dom';
import { GLOSSARY } from '../copy/glossary';

const OPEN_DELAY_MS = 120;
const HINT_DELAY_MS = 350; // 칸과 목록을 지나가는 중에는 띄우지 않는다
const CLOSE_DELAY_MS = 160;
const GAP = 8;
const EDGE = 12;

/** 한 번에 하나만 연다. 고정된 말풍선이 있으면 마우스를 올린 것으로는 빼앗지 않는다 */
let opened: { close: () => void; pinned: boolean } | null = null;
const claim = (close: () => void, pin: boolean) => {
  if (opened && opened.close !== close) {
    if (!pin && opened.pinned) return false;
    opened.close();
  }
  opened = { close, pinned: pin };
  return true;
};
const release = (close: () => void) => { if (opened?.close === close) opened = null; };

/** 스스로 동작이 없는 글자의 설명: 키보드로 닿고 누르면 고정된다 */
export const infoHint = (text: string | null | undefined, title?: string | null) => (text
  ? { 'data-hint': text, 'data-hint-title': title ?? undefined, 'data-hint-pin': '', tabIndex: 0 }
  : {});

/** 기준 요소 아래(자리가 없으면 위)에 놓는다. 기준이 화면 밖으로 나가거나 사라지면 닫는다 */
function useCardPosition(anchor: () => Element | null, active: unknown, pop: RefObject<HTMLDivElement | null>, onGone: () => void) {
  const [pos, setPos] = useState<{ left: number; top: number } | null>(null);
  useLayoutEffect(() => {
    if (!active) return;
    const place = () => {
      const el = anchor(), p = pop.current;
      if (!el?.isConnected || !p) return onGone();
      const a = el.getBoundingClientRect();
      if (a.bottom < 0 || a.top > innerHeight) return onGone();
      if (el.hasAttribute('data-hint-side') && a.right + GAP + p.offsetWidth <= innerWidth - EDGE) {
        return setPos({ left: a.right + GAP, top: Math.max(EDGE, Math.min(a.top + a.height / 2 - p.offsetHeight / 2, innerHeight - p.offsetHeight - EDGE)) });
      }
      const left = Math.max(EDGE, Math.min(a.left + a.width / 2 - p.offsetWidth / 2, innerWidth - p.offsetWidth - EDGE));
      const below = a.bottom + GAP + p.offsetHeight <= innerHeight - EDGE;
      setPos({ left, top: below ? a.bottom + GAP : Math.max(EDGE, a.top - GAP - p.offsetHeight) });
    };
    place();
    addEventListener('scroll', place, true);
    addEventListener('resize', place);
    return () => { removeEventListener('scroll', place, true); removeEventListener('resize', place); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [active]);
  return active ? pos : null;
}

function Card({ ref, id, title, text, pos, pass, onEnter, onLeave }: {
  ref: Ref<HTMLDivElement>; id: string; title: string | null; text: ReactNode; pos: { left: number; top: number } | null;
  pass?: boolean; onEnter?: () => void; onLeave?: (e: React.PointerEvent) => void;
}) {
  return createPortal(
    <div ref={ref} id={id} role="tooltip" className={`term-pop${pass ? ' pass' : ''}`} style={pos ?? { left: 0, top: 0, visibility: 'hidden' }}
      onClick={e => e.stopPropagation()} onPointerEnter={onEnter} onPointerLeave={onLeave}>
      {title && <b>{title}</b>}
      <p>{text}</p>
    </div>, document.body);
}

export function Term({ k }: { k: string }) {
  const [open, setOpen] = useState(false);
  const [pinned, setPinned] = useState(false);
  const anchor = useRef<HTMLSpanElement>(null);
  const pop = useRef<HTMLDivElement>(null);
  const timer = useRef(0);
  const id = useId();

  const close = useCallback(() => {
    clearTimeout(timer.current);
    setOpen(false);
    setPinned(false);
  }, []);
  const pos = useCardPosition(() => anchor.current, open, pop, close);

  const show = (pin: boolean) => {
    clearTimeout(timer.current);
    if (!claim(close, pin)) return;
    setOpen(true);
    if (pin) setPinned(true);
  };
  const toggle = () => { if (pinned) close(); else show(true); };
  const later = (fn: () => void, ms: number) => { clearTimeout(timer.current); timer.current = window.setTimeout(fn, ms); };
  const leave = (e: React.PointerEvent) => { if (e.pointerType === 'mouse' && !pinned) later(close, CLOSE_DELAY_MS); };

  useEffect(() => {
    if (!open) return;
    const outside = (e: PointerEvent) => {
      const t = e.target as Node;
      if (!anchor.current?.contains(t) && !pop.current?.contains(t)) close();
    };
    // 대화상자 안에서도 Esc 는 말풍선만 닫는다
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') { e.stopPropagation(); close(); } };
    document.addEventListener('pointerdown', outside, true);
    document.addEventListener('keydown', esc, true);
    return () => {
      document.removeEventListener('pointerdown', outside, true);
      document.removeEventListener('keydown', esc, true);
      release(close);
    };
  }, [open, close]);

  useEffect(() => () => clearTimeout(timer.current), []);

  return (
    <>
      <span ref={anchor} className={`term ${open ? 'on' : ''}`} role="button" tabIndex={0} aria-label={`${k} 설명`} aria-expanded={open} aria-describedby={open ? id : undefined}
        onPointerEnter={e => { if (e.pointerType === 'mouse') later(() => show(false), OPEN_DELAY_MS); }}
        onPointerLeave={leave}
        onFocus={e => { if (e.currentTarget.matches(':focus-visible')) show(false); }}
        onBlur={() => { if (!pop.current?.matches(':hover')) close(); }}
        // 제목 줄(summary) · 라벨 · 줄 단추 안에 있어도 그 동작을 일으키지 않는다
        onClick={e => { e.preventDefault(); e.stopPropagation(); toggle(); }}
        onKeyDown={e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); e.stopPropagation(); toggle(); } }}>?</span>
      {open && <Card ref={pop} id={id} title={k} text={GLOSSARY[k]} pos={pos}
        onEnter={() => clearTimeout(timer.current)} onLeave={leave} />}
    </>
  );
}

/** 글자가 잘렸는지(이름이 길어 말줄임된 칸에서만 띄우려고) */
const isClipped = (el: HTMLElement) => [el, ...el.querySelectorAll<HTMLElement>('span, b')].some(x => x.scrollWidth > x.clientWidth + 1);
const hintOf = (t: EventTarget | null) => {
  const el = t instanceof Element ? t.closest<HTMLElement>('[data-hint]:not([data-hint=""])') : null;
  return el && (!el.hasAttribute('data-hint-clip') || isClipped(el)) ? el : null;
};

/** data-hint 요소 전체를 맡는 한 겹. 앱에 하나만 둔다(UIProvider) */
export function HintLayer() {
  type Hint = { el: HTMLElement; title: string | null; text: string; pinned: boolean };
  const [hint, setHint] = useState<Hint | null>(null);
  const cur = useRef<Hint | null>(null);
  const pop = useRef<HTMLDivElement>(null);
  const timer = useRef(0);
  const id = useId();

  const close = useCallback(function closeHint() {
    clearTimeout(timer.current);
    cur.current = null;
    setHint(null);
    release(closeHint);
  }, []);
  const pos = useCardPosition(() => cur.current?.el ?? null, hint?.el ?? null, pop, close);

  useEffect(() => {
    const later = (fn: () => void, ms: number) => { clearTimeout(timer.current); timer.current = window.setTimeout(fn, ms); };
    const show = (el: HTMLElement, pin: boolean) => {
      clearTimeout(timer.current);
      const text = el.getAttribute('data-hint');
      if (!text || !claim(close, pin)) return;
      const next = { el, title: el.getAttribute('data-hint-title'), text, pinned: pin };
      cur.current = next;
      setHint(next);
    };
    const over = (e: PointerEvent) => {
      if (e.pointerType !== 'mouse') return;
      if (pop.current?.contains(e.target as Node)) return clearTimeout(timer.current);
      const el = hintOf(e.target);
      if (el && el === cur.current?.el) return clearTimeout(timer.current);
      if (el) return later(() => show(el, false), cur.current ? OPEN_DELAY_MS : HINT_DELAY_MS);
      if (cur.current && !cur.current.pinned) return later(close, CLOSE_DELAY_MS);
      clearTimeout(timer.current);
    };
    // 창 밖으로 나가면 pointerover 가 오지 않는다
    const out = (e: PointerEvent) => {
      if (e.pointerType !== 'mouse' || e.relatedTarget) return;
      if (cur.current && !cur.current.pinned) later(close, CLOSE_DELAY_MS); else clearTimeout(timer.current);
    };
    // 지도를 휠로 움직이면 마커가 카드에서 멀어진다
    const wheel = () => { if (cur.current && !cur.current.pinned) close(); else clearTimeout(timer.current); };
    const focusIn = (e: FocusEvent) => {
      const el = hintOf(e.target);
      if (el?.matches(':focus-visible')) show(el, false);
    };
    const focusOut = (e: FocusEvent) => {
      if (cur.current && hintOf(e.target) === cur.current.el && !pop.current?.matches(':hover')) close();
    };
    const outside = (e: PointerEvent) => {
      const h = cur.current;
      if (h && hintOf(e.target) !== h.el && !pop.current?.contains(e.target as Node)) close();
    };
    const pinToggle = (el: HTMLElement) => {
      if (cur.current?.el === el && cur.current.pinned) close(); else show(el, true);
    };
    const click = (e: MouseEvent) => {
      if (pop.current?.contains(e.target as Node)) return;
      const el = hintOf(e.target);
      if (el?.hasAttribute('data-hint-pin')) pinToggle(el);
      else if (cur.current && !cur.current.pinned) close(); // 단추를 누르면 설명을 치운다
    };
    const key = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && cur.current) { e.stopPropagation(); close(); return; }
      if (e.key !== 'Enter' && e.key !== ' ') return;
      const el = hintOf(e.target);
      if (el?.hasAttribute('data-hint-pin') && el === e.target) { e.preventDefault(); pinToggle(el); }
    };
    document.addEventListener('pointerover', over);
    document.addEventListener('pointerout', out);
    document.addEventListener('wheel', wheel, { capture: true, passive: true });
    document.addEventListener('focusin', focusIn);
    document.addEventListener('focusout', focusOut);
    document.addEventListener('pointerdown', outside, true);
    // 지도 마커는 클릭을 위로 전하지 않으므로 잡는 단계에서 받는다
    document.addEventListener('click', click, true);
    document.addEventListener('keydown', key, true);
    return () => {
      clearTimeout(timer.current);
      document.removeEventListener('pointerover', over);
      document.removeEventListener('pointerout', out);
      document.removeEventListener('wheel', wheel, { capture: true });
      document.removeEventListener('focusin', focusIn);
      document.removeEventListener('focusout', focusOut);
      document.removeEventListener('pointerdown', outside, true);
      document.removeEventListener('click', click, true);
      document.removeEventListener('keydown', key, true);
    };
  }, [close]);

  useEffect(() => {
    if (!hint) return;
    hint.el.setAttribute('aria-describedby', id);
    return () => hint.el.removeAttribute('aria-describedby');
  }, [hint, id]);

  // 올려서 뜬 카드는 아래 칸을 막지 않는다(목록과 격자에서 다음 칸으로 그대로 옮겨 간다)
  return hint && <Card ref={pop} id={id} title={hint.title} text={hint.text} pos={pos} pass={!hint.pinned} />;
}
