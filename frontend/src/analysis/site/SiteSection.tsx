// 지도 패널의 '내 사업장'(기능명세 9행): 등록한 사업장 목록과 등록 · 수정 · 삭제, 사업장 고르기.
// 고른 사업장은 지도에 크게 보이고, 아래 카드에 민감지역 내 · 근접 판정과 반경 안 집계(8 · 10행)가 나온다.

import { useState } from 'react';
import { api, ApiError, type Site, type SiteDetail } from '../../lib/api';
import { useMapView } from '../scene';
import { SiteCard } from './SiteCard';
import { SiteModal } from './SiteForm';

const message = (e: unknown, what: string) => (e instanceof ApiError ? `${what} ${e.message}` : what);
const haText = (v: number) => `${v.toLocaleString('ko-KR', { maximumFractionDigits: 2 })} ha`;

export function SiteSection() {
  const st = useMapView().sites;
  const [error, setError] = useState<string | null>(null);
  const [status, setStatus] = useState<string | null>(null);
  /** 열린 대화상자: 등록이면 site 없음, 수정이면 그 사업장 상세 */
  const [modal, setModal] = useState<{ site?: SiteDetail } | null>(null);
  const [confirmId, setConfirmId] = useState<number | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);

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
      if (st.site?.id === s.id) st.chooseSite(null);
      st.reload();
    } catch (e) {
      setError(message(e, '삭제하지 못했습니다.'));
    }
    setConfirmId(null);
    setBusyId(null);
  };

  const saved = (s: Site) => {
    setStatus(modal?.site ? `'${s.name}' 사업장을 저장했습니다.` : `'${s.name}' 사업장을 등록했습니다.`);
    // 새로 등록한 사업장은 바로 골라 지도에서 보여 준다
    if (!modal?.site) st.chooseSite(s.id, s);
    setModal(null);
    st.reload();
  };

  const sites = st.sites;
  return (
    <section>
      <div className="lbl-row">
        <div className="lbl">내 사업장</div>
        <button type="button" className="mini primary" onClick={() => { setStatus(null); setModal({}); }}>＋ 사업장 등록</button>
      </div>
      {(error || st.listError) && <p className="form-error" role="alert">{error ?? `사업장 목록을 받지 못했습니다. ${st.listError}`}</p>}
      {status && <p className="note" role="status">{status}</p>}
      {sites === null ? (
        !st.listError && <div className="empty-note">사업장 목록을 받는 중…</div>
      ) : sites.length === 0 ? (
        <div className="empty-note">아직 등록한 사업장이 없습니다.</div>
      ) : (
        <ul className="site-list">
          {sites.map(s => (
            <li key={s.id} className={`site-row${s.id === st.site?.id ? ' on' : ''}`}>
              <button type="button" className="site-main" aria-pressed={s.id === st.site?.id}
                title={s.id === st.site?.id ? '지금 보고 있는 사업장' : '이 사업장을 지도에서 보기'} onClick={() => st.chooseSite(s.id)}>
                <b>{s.name}</b>
                <small>{s.regionName ?? '지역 정보 없음'}</small>
                <small>
                  {[s.industryName ?? '업종 입력 전', s.areaHa != null ? haText(s.areaHa) : null, s.hasBoundary ? '영역 있음' : null]
                    .filter(Boolean).join(' · ')}
                </small>
              </button>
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
      {st.site && <SiteCard />}
      {modal && <SiteModal site={modal.site} onClose={() => setModal(null)} onSaved={saved} />}
    </section>
  );
}
