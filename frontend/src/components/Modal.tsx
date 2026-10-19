// 대화상자: 브라우저의 <dialog> 를 화면 맨 위에 띄운다. 열려 있는 동안 뒤 화면은 누를 수 없고, Esc 나 × 로 닫는다.
// 바깥을 눌러서는 닫지 않는다(적던 양식이 실수로 사라지지 않게).

import { useId, useLayoutEffect, useRef, type ReactNode } from 'react';

export function Modal({ title, onClose, className, children }: {
  title: string;
  onClose: () => void;
  className?: string;
  children: ReactNode;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();

  // 안쪽 화면(지도 등)이 크기를 잴 수 있게, 안쪽이 그려지기 전에 연다
  useLayoutEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
    return () => d?.close();
  }, []);

  return (
    <dialog
      ref={ref}
      className={`modal${className ? ` ${className}` : ''}`}
      aria-labelledby={titleId}
      onCancel={e => {
        // Esc: 브라우저가 스스로 닫지 않게 하고, 연 쪽이 닫는다(연 쪽 상태와 어긋나지 않게)
        e.preventDefault();
        onClose();
      }}
    >
      <div className="modal-h">
        <h2 id={titleId}>{title}</h2>
        <button type="button" className="modal-x" aria-label="닫기" onClick={onClose}>
          ×
        </button>
      </div>
      {children}
    </dialog>
  );
}
