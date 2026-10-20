// 지도 패널의 '내 사업장'(기능명세 9행): 등록한 사업장 목록과 등록 · 수정 · 삭제.
// 지도 위 사업장 표시와 주변 보호지역 집계는 이 목록 위에 따로 붙인다.

import { useEffect, useState } from 'react';
import { api, ApiError, type Site, type SiteDetail } from '../../lib/api';
import { SiteModal } from './SiteForm';

const message = (e: unknown, what: string) => (e instanceof ApiError ? `${what} ${e.message}` : what);
const haText = (v: number) => `${v.toLocaleString('ko-KR', { maximumFractionDigits: 2 })} ha`;

export function SiteSection() {
  const [sites, setSites] = useState<Site[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [status, setStatus] = useState<string | null>(null);
  /** 열린 대화상자: 등록이면 site 없음, 수정이면 그 사업장 상세 */
  const [modal, setModal] = useState<{ site?: SiteDetail } | null>(null);
  const [confirmId, setConfirmId] = useState<number | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);

  // 이 값을 올리면 목록을 다시 받는다(등록 · 수정 · 삭제 뒤)
  const [version, setVersion] = useState(0);
  const reload = () => setVersion(v => v + 1);

  useEffect(() => {
    let live = true;
    api.get<Site[]>('/sites')
      .then(rows => {
        if (!live) return;
        setSites(rows);
        setError(null);
      })
      .catch(e => live && setError(message(e, '사업장 목록을 받지 못했습니다.')));
    return () => {
      live = false;
    };
  }, [version]);

  const edit = async (id: number) => {
    setBusyId(id);
    try {
      setModal({ site: await api.get<SiteDetail>(`/sites/${id}`) });
      setError(null);
    } catch (e) {
      setError(message(e, '사업장을 열지 못했습니다.'));
    }
    setBusyId(null);
  };

  const remove = async (s: Site) => {
    setBusyId(s.id);
    try {
      await api.del(`/sites/${s.id}`);
      setStatus(`'${s.name}' 사업장을 삭제했습니다.`);
      setError(null);
      reload();
    } catch (e) {
      setError(message(e, '삭제하지 못했습니다.'));
    }
    setConfirmId(null);
    setBusyId(null);
  };

  const saved = (s: Site) => {
    setStatus(modal?.site ? `'${s.name}' 사업장을 저장했습니다.` : `'${s.name}' 사업장을 등록했습니다.`);
    setModal(null);
    reload();
  };

  return (
    <section>
      <div className="lbl-row">
        <div className="lbl">내 사업장</div>
        <button type="button" className="mini primary" onClick={() => { setStatus(null); setModal({}); }}>＋ 사업장 등록</button>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
      {status && <p className="note" role="status">{status}</p>}
      {sites === null ? (
        !error && <div className="empty-note">사업장 목록을 받는 중…</div>
      ) : sites.length === 0 ? (
        <div className="empty-note">아직 등록한 사업장이 없습니다.</div>
      ) : (
        <ul className="site-list">
          {sites.map(s => (
            <li key={s.id} className="site-row">
              <div className="site-main">
                <b>{s.name}</b>
                <small>{s.regionName ?? '지역 정보 없음'}</small>
                <small>
                  {[s.industryName ?? '업종 입력 전', s.areaHa != null ? haText(s.areaHa) : null, s.hasBoundary ? '영역 있음' : null]
                    .filter(Boolean).join(' · ')}
                </small>
              </div>
              {confirmId === s.id ? (
                <div className="site-act">
                  <span>삭제할까요?</span>
                  <button type="button" className="mini danger" disabled={busyId === s.id} onClick={() => remove(s)}>삭제</button>
                  <button type="button" className="mini" onClick={() => setConfirmId(null)}>취소</button>
                </div>
              ) : (
                <div className="site-act">
                  <button type="button" className="mini" disabled={busyId === s.id} onClick={() => edit(s.id)}>수정</button>
                  <button type="button" className="mini" onClick={() => setConfirmId(s.id)}>삭제</button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      {modal && <SiteModal site={modal.site} onClose={() => setModal(null)} onSaved={saved} />}
    </section>
  );
}
