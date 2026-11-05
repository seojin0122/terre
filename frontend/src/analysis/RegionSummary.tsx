// 고른 지역의 자연 현황 요약(기능명세 8행: 면적 · 고도 · 겹치는 보호지역 · 보호종 기록)과
// 보호종 사진 카드(11행: 종명 · 등급 · 사진과 관리자가 고른 분류 정보(#98). 위치는 보여 주지 않는다). 자료가 없으면 0 이 아니라 '데이터 없음'으로 보인다.

import type { RegionDetail, SpeciesCard } from '../lib/api';
import { useMapView } from './scene';

const LEVEL_NAME = { SIDO: '시도', SGG: '시군구', EMD: '읍면동' } as const;

const km2 = (v: number) => (v < 1 ? v.toFixed(2) : v < 100 ? v.toFixed(1) : Math.round(v).toLocaleString('ko-KR'));
/** 아주 작게 겹쳐 반올림하면 0 인 곳도 목록에 있으니 "0.01 미만"으로 적는다 */
const km2Row = (v: number) => (v < 0.01 ? '0.01 km² 미만' : `${km2(v)} km²`);
const pct = (share: number) => (share < 0.001 ? '0.1% 미만' : `${(share * 100).toFixed(1)}%`);
const m = (v: number | null) => (v == null ? '데이터 없음' : `${Math.round(v).toLocaleString('ko-KR')} m`);
const gradeLabel = (g: string | null | undefined) => (g === 'I' ? 'Ⅰ급' : g === 'II' ? 'Ⅱ급' : '');
/** 출처 이름에 붙은 자료 코드(예: "(LT_C_WKMSTRM)")는 빼고 보여 준다 */
const sourceName = (s: string | null | undefined) => (s ?? '').replace(/\s*\(LT_[A-Z0-9_]+\)/g, '');

export function RegionSummary() {
  const { picked, info } = useMapView();
  if (!picked.length) return null;
  if (info.loading) {
    return (
      <section>
        <div className="lbl">지역 요약</div>
        <div className="empty-note">지역 요약을 받는 중…</div>
      </section>
    );
  }
  const d = info.detail;
  return (
    <>
      <section>
        <div className="lbl">
          지역 요약 <small>{d && d.codes.length > 1 ? `읍면동 ${d.codes.length}곳을 합친 구역` : '행정경계 기준'}</small>
        </div>
        {d ? <Tiles d={d} /> : <p className="form-error" role="alert">지역 요약을 받지 못했습니다. {info.detailError}</p>}
      </section>
      {d && <Protected d={d} />}
      <Species d={d} cards={info.species} error={info.speciesError} />
    </>
  );
}

function Tiles({ d }: { d: RegionDetail }) {
  const e = d.elevation;
  const t = d.protectedTotal;
  return (
    <>
      <div className="rg-tiles">
        <div className="rg-tile s">
          <span>면적</span>
          <b>{km2(d.areaKm2)}<small>km²</small></b>
          <em>{d.codes.length > 1 ? `읍면동 ${d.codes.length}곳` : LEVEL_NAME[d.level]}</em>
        </div>
        <div className="rg-tile">
          <span>고도</span>
          {e?.meanM != null ? <b>{Math.round(e.meanM).toLocaleString('ko-KR')}<small>m 평균</small></b> : <b>-</b>}
          <em>{e && e.minM != null ? `최저 ${m(e.minM)} · 최고 ${m(e.maxM)}` : '데이터 없음'}</em>
        </div>
        <div className="rg-tile n">
          <span>겹치는 보호지역</span>
          {d.protectedLayer ? (
            <>
              <b>{t.designations}<small>건</small></b>
              <em>{t.designations ? `합친 면적 ${km2Row(t.overlapKm2)}` : '겹치는 곳 없음'}</em>
            </>
          ) : (
            <><b>-</b><em>데이터 없음</em></>
          )}
        </div>
        <div className="rg-tile w">
          <span>보호종 관측 기록</span>
          {d.species.endangeredCount ? (
            <>
              <b>{d.species.endangeredCount}<small>종</small></b>
              <em>멸종위기 Ⅰ급 {d.species.grade1}종</em>
            </>
          ) : (
            <><b>-</b><em>확인된 기록 없음</em></>
          )}
        </div>
      </div>
      <div className="src"><em className="c-high">신뢰도 높음</em><em className="v">Verified</em><span className="s">행정경계: {sourceName(d.boundarySource)}{e ? ` · 고도: ${e.source}` : ''}</span></div>
    </>
  );
}

/** 겹치는 보호지역(지정 한 건씩, 국립공원 주변 3km 는 참고 범위라 뺀다). 합친 면적은 같은 곳을 한 번만 센 값 */
function Protected({ d }: { d: RegionDetail }) {
  const rows = d.protectedAreas.filter(p => p.kind !== 'NATIONAL_PARK_3KM');
  if (!rows.length) return null;
  const summed = rows.reduce((a, p) => a + p.overlapKm2, 0);
  return (
    <section>
      <div className="lbl">보호지역 <small>겹치는 면적</small></div>
      <div className="plist">
        {rows.slice(0, 8).map(p => (
          <div key={p.id} className="prow">
            <span><b>{p.name}</b><small>{p.kindName}</small></span>
            <em>{km2Row(p.overlapKm2)} · {pct(p.shareOfRegion)}</em>
          </div>
        ))}
      </div>
      {rows.length > 8 && <p className="note">외 {rows.length - 8}건</p>}
      {summed - d.protectedTotal.overlapKm2 >= 0.01 && (
        <p className="note">
          같은 곳이 여러 제도로 지정된 경우가 있어, 합친 면적({km2(d.protectedTotal.overlapKm2)} km²)은 목록 면적을 더한 값({km2(summed)} km²)보다 작습니다.
        </p>
      )}
      <div className="src"><em className="c-high">신뢰도 높음</em><em className="v">Verified</em><span className="s">{sourceName(rows[0].source)}{rows[0].asOf ? ` · ${rows[0].asOf} 기준` : ''}</span></div>
    </section>
  );
}

/** 국명을 숨긴 설정(#97)이면 이름 대신 쓰는 표제 */
const NO_NAME = '보호종';
/** 표시 설정이 손상되면(INVALID) 서버는 카드를 빈 객체로 보낸다. 선택 0개인 정상 카드는 등급 · 사진 · displayFields 키가 남는다 */
const isHiddenCard = (c: SpeciesCard) => Object.keys(c).length === 0;

/**
 * 보호종 사진 카드: 멸종위기 등급 순 5종. 관측 위치는 보여 주지 않는다.
 * 분류 정보는 관리자가 역할별로 고른 displayFields 를 받은 순서대로 그린다(#98). 서버가 뺀 키는 다른 값으로 채우지 않는다
 */
export function Species({ d, cards, error }: { d: RegionDetail | null; cards: SpeciesCard[]; error: string | null }) {
  const shown = cards.filter(c => !isHiddenCard(c));
  const hidden = cards.length - shown.length;
  const withPhoto = shown.filter(c => c.photoUrl);
  return (
    <section>
      <div className="lbl">보호종 <small>{shown.length ? '멸종위기 등급 순 · 상위 5종' : ''}</small></div>
      {error ? (
        <p className="form-error" role="alert">보호종 카드를 받지 못했습니다. {error}</p>
      ) : shown.length ? (
        <>
          <div className="spc">
            {shown.map((c, i) => (
              <div key={c.ktsn ?? `card-${i}`} className="sp">
                <span className={`ph${c.photoUrl ? '' : ' noimg'}`}>
                  {c.photoUrl ? <img src={c.photoUrl} alt={`${c.koreanName ?? NO_NAME} 사진`} loading="lazy" /> : <span className="none">사진 없음</span>}
                  {c.grade && <span className={`gr${c.grade === 'I' ? ' g1' : ''}`}>{gradeLabel(c.grade)}</span>}
                </span>
                <div className="tx">
                  <b title={c.koreanName ?? NO_NAME}>{c.koreanName ?? NO_NAME}</b>
                  {c.grade && <span>멸종위기 야생생물 {gradeLabel(c.grade)}</span>}
                  {!!c.displayFields?.length && (
                    <dl className="sp-info">
                      {c.displayFields.map(f => (
                        <div key={f.key}><dt>{f.label}</dt><dd>{f.value?.trim() ? f.value : '데이터 없음'}</dd></div>
                      ))}
                    </dl>
                  )}
                </div>
              </div>
            ))}
          </div>
          {hidden > 0 && <p className="note">표시 설정을 확인하지 못한 카드 {hidden}개는 보이지 않습니다.</p>}
          {d && <p className="note">{d.species.note}</p>}
          {withPhoto.length > 0 && (
            <details className="credit">
              <summary>사진 출처</summary>
              <ul>
                {withPhoto.map((c, i) => (
                  <li key={c.ktsn ?? `credit-${i}`}>
                    {c.koreanName ?? `${NO_NAME} 사진`}: {c.photoPage ? <a href={c.photoPage} target="_blank" rel="noreferrer">{c.photoCredit ?? '원본'}</a> : c.photoCredit}
                  </li>
                ))}
              </ul>
            </details>
          )}
        </>
      ) : hidden > 0 ? (
        <div className="empty-note" role="status">종 정보 표시 설정을 확인하지 못해 보호종 카드를 보여 드릴 수 없습니다. 관리자에게 문의해 주세요.</div>
      ) : (
        <div className="empty-note">{d?.species.note ?? '확인된 관측 기록이 없습니다.'}</div>
      )}
    </section>
  );
}
