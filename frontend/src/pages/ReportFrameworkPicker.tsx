// 공시 기준 바꾸기 창(#102, 기능명세 F-19 · 화면명세서 S-16 ②): 기업 담당자가 보고서에서 볼 공시 기준을 하나 이상 고른다.
// 체크박스 모양 · 검증은 첫 설정(Welcome.tsx)과 같다. 하나도 고르지 않으면 저장 버튼을 막고, 서버가 400 을 주면 그 문구를 보인다.
// 저장에 성공했을 때만 서버가 돌려준 목록을 onSaved 로 넘긴다. 실패하면 창을 열어 둔 채 고른 값을 지킨다.
// 저장하는 동안에는 취소 · × · Esc 로 닫지 않는다. 닫을 수 있으면 다시 연 창에서 또 저장해 요청이 겹치고, 앞 요청의 응답이 새 창을 닫는다.

import { useState, type FormEvent } from 'react';
import { Modal } from '../components/Modal';
import { LoadError } from '../components/LoadError';
import { ApiError, referenceApi, reportApi, type Framework } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { REPORT_TEXT as T } from '../copy/report';

/** 공시 기준 바꾸기 대화상자. selected 는 지금 기업이 고른 코드(고른 게 없으면 []) */
export function FrameworkPickerModal({ selected, onClose, onSaved }: {
  selected: string[];
  onClose: () => void;
  onSaved: (frameworks: Framework[]) => void;
}) {
  // 저장 중인지는 창 쪽에서 들고 있어, 저장하는 동안 닫기를 막는다
  const [busy, setBusy] = useState(false);
  const close = () => {
    if (!busy) onClose();
  };
  return (
    <Modal title={T.changeTitle} className="report-modal" onClose={close}>
      <FrameworkPickerForm selected={selected} busy={busy} setBusy={setBusy} onCancel={close} onSaved={onSaved} />
    </Modal>
  );
}

function FrameworkPickerForm({ selected, busy, setBusy, onCancel, onSaved }: {
  selected: string[];
  busy: boolean;
  setBusy: (busy: boolean) => void;
  onCancel: () => void;
  onSaved: (frameworks: Framework[]) => void;
}) {
  const list = useLoad('frameworks', referenceApi.frameworks, T.changeListError);
  const [codes, setCodes] = useState<string[]>(selected);
  const [error, setError] = useState<string | null>(null);
  const none = codes.length === 0;

  const toggle = (code: string) => {
    setError(null);
    setCodes(cs => (cs.includes(code) ? cs.filter(c => c !== code) : [...cs, code]));
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (busy || none || !list.data) return;
    setBusy(true);
    setError(null);
    try {
      // 받은 목록 순서대로 보낸다(겹치는 코드는 없다)
      const frameworkCodes = list.data.map(f => f.code).filter(c => codes.includes(c));
      onSaved(await reportApi.changeFrameworks({ frameworkCodes }));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : T.saveError);
      setBusy(false);
    }
  };

  return (
    <form className="report-form" onSubmit={submit} noValidate>
      <p className="report-meta">{T.changeNote}</p>
      <fieldset className="choice" aria-describedby={none ? 'fw-pick-err' : undefined}>
        <legend>
          {T.changeLegend} <small>{T.changeMany}</small>
        </legend>
        {list.error && <LoadError message={list.error} retryLabel={T.retry} onRetry={list.retry} />}
        {list.loading && <p className="report-meta">{T.changeListLoading}</p>}
        {list.data && (
          <div className="choice-list">
            {list.data.map(f => (
              <label key={f.code} className={`choice-item${codes.includes(f.code) ? ' on' : ''}`}>
                <input type="checkbox" value={f.code} checked={codes.includes(f.code)} disabled={busy}
                  onChange={() => toggle(f.code)} />
                <b>{f.name}</b>
              </label>
            ))}
          </div>
        )}
        {none && list.data && <p id="fw-pick-err" className="field-error">{T.changeRequired}</p>}
      </fieldset>
      {error && <p className="form-error" role="alert">{error}</p>}
      <div className="form-btns">
        <button type="button" className="btn" disabled={busy} onClick={onCancel}>{T.cancel}</button>
        <button type="submit" className="btn primary" disabled={busy || none || !list.data}>{busy ? T.saving : T.save}</button>
      </div>
    </form>
  );
}
