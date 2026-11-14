// 화면 공통: 알림 문구(toast)와 대화상자(modal)

import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import { ApiError } from './api';
import { HintLayer } from './term';

interface UI {
  toast: (m: string) => void;
  fail: (e: unknown) => void;
  openModal: (n: ReactNode) => void;
  closeModal: () => void;
  /** 대화상자가 열려 있는지(떠 있는 알림이 입력 단추를 가리지 않게) */
  modalOpen: boolean;
}

const Ctx = createContext<UI | null>(null);

export function UIProvider({ children }: { children: ReactNode }) {
  const [msg, setMsg] = useState('');
  const [modal, setModal] = useState<ReactNode>(null);
  const t = useRef(0);
  /** 대화상자에서 입력했거나 지도를 눌렀는지. 그랬으면 바깥 클릭 · Esc 로 닫지 않고, 닫기 · 취소 단추로만 닫는다 */
  const touched = useRef(false);
  const toast = useCallback((m: string) => {
    setMsg(m);
    clearTimeout(t.current);
    t.current = window.setTimeout(() => setMsg(''), 2600);
  }, []);
  const fail = useCallback((e: unknown) => toast(e instanceof ApiError ? e.message : '요청을 처리하지 못했습니다. 다시 시도하세요.'), [toast]);
  const closeModal = useCallback(() => setModal(null), []);
  useEffect(() => { touched.current = false; }, [modal]);
  useEffect(() => {
    const k = (e: KeyboardEvent) => { if (e.key === 'Escape' && !touched.current) setModal(null); };
    document.addEventListener('keydown', k);
    return () => document.removeEventListener('keydown', k);
  }, []);
  return (
    <Ctx.Provider value={{ toast, fail, openModal: setModal, closeModal, modalOpen: modal != null }}>
      {children}
      <div id="modal" className={`ovl ${modal ? '' : 'hide'}`} onClick={e => { if ((e.target as HTMLElement).id === 'modal' && !touched.current) setModal(null); }}>
        <div className="mdl" role="dialog" aria-modal="true" id="mdl"
          onInput={() => { touched.current = true; }} onChange={() => { touched.current = true; }}
          onPointerDown={e => { if ((e.target as HTMLElement).closest('.maplibregl-map')) touched.current = true; }}>
          <button className="x" aria-label="닫기" onClick={() => setModal(null)}>✕</button>
          {modal}
        </div>
      </div>
      <div className={`toast ${msg ? 'show' : ''}`} id="toast" role="status">{msg}</div>
      <HintLayer />
    </Ctx.Provider>
  );
}

/** optional: 대화상자가 없을 수도 있는 곳(시험 렌더 등)에서는 null 을 돌려준다 */
export function useUI(): UI;
export function useUI(optional: true): UI | null;
export function useUI(optional = false) {
  const u = useContext(Ctx);
  if (!u && !optional) throw new Error('UIProvider 안에서만 쓸 수 있습니다');
  return u;
}
