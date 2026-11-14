// 지도(현황) 오른쪽 카드: 사업장을 고르면 민감지역 내 · 근접 판정(기능명세 10행)을 한 문장으로 먼저 보여 주고,
// 그 읍면동의 보호종 사진 카드(11행: 상위 5종, 위치 없음), 반경 안 집계(8행), 지역 요약(8행: 면적 · 고도 · 겹치는 보호지역),
// 사업장 등록 값(9행)을 차례로 둔다. 사업장을 고르지 않았으면 고른 지역의 자연 현황 또는 내 사업장 전체를 요약한다.
// 레이어 켜고 끄기(7행)는 지도 위 칩(MapChips)이 맡는다.

import { Link, useSearchParams } from 'react-router';
import { api, type RegionDetail, type SiteNearby, type SpeciesCard } from '../../lib/api';
import { gradeLabel, siteIssueText, siteLocText, siteTone, sourceName, Src, Term } from '../../lib/format';
import { ConfirmModal } from '../../components/Modals';
import { AddSiteModal, EditSiteModal } from '../../components/SiteForm';
import { Hero } from '../../components/Hero';
import { Icon } from '../../components/Icon';
import { useMapView } from '../scene';
import { isSingleSiteRegion } from '../regionSelection';
import '../styles/species-info.css';
import { infoHint } from '../../lib/term';
import { customerId } from '../../lib/customerContext';

const m = (v: number | null | undefined) => (v == null ? '데이터 없음' : `${Math.round(v).toLocaleString()} m`);
const km2 = (v: number) => (v < 1 ? v.toFixed(2) : v < 100 ? v.toFixed(1) : Math.round(v).toLocaleString());
/** 목록 한 줄의 겹친 면적. 반올림하면 0 인 아주 작은 겹침도 목록에 있으니 "0.01 미만"으로 적는다 */
const km2Row = (v: number) => (v < 0.01 ? '0.01 km² 미만' : `${km2(v)} km²`);
/** 목록의 주소: 모든 사업장이 같은 시도면 시도를 뺀다(같은 말을 줄마다 쓰지 않게) */
const shortRegion = (name: string | null, all: (string | null)[]) => {
  if (!name) return null;
  const first = name.split(' ')[0];
  return all.every(x => x?.split(' ')[0] === first) && name.includes(' ') ? name.slice(first.length + 1) : name;
};

export function LocateView() {
  const app = useMapView();
  const corp = app.me?.role === 'CORP';
  const addSite = () => app.ui.openModal(<AddSiteModal onDone={app.selectRegisteredSite} />);
  return (
    <>
      <div className={`panel-b enter ${app.regionBusy ? 'is-busy' : ''}`} aria-busy={app.regionBusy} key={app.site && !app.regionFocus ? `s${app.site.id}` : app.region ? `r${app.region.codes.join()}` : 'all'}>
        {app.regionFailed && <div className="notebox warn" role="alert"><span>지역 정보를 불러오지 못했습니다.</span><button className="mini" onClick={app.retryRegion}>다시 불러오기</button></div>}
        {app.site && !app.regionFocus ? <SiteView /> : app.region ? <RegionView r={app.region} /> : <Overview />}
        {!app.site && <SiteList />}
      </div>
      <div className="panel-f">{app.site
        ? <div className="cta-row">
            {corp && <Link className="ghost" to={`/materials?site=${app.site.id}&org=${app.site.orgId}`}><Icon name="file" size={16} /> 문서</Link>}
            <Link className="primary" to={`/diagnosis?site=${app.site.id}&org=${app.site.orgId}`}>{app.site.lastAssessmentId ? '진단 보기' : '진단하기'} <span aria-hidden="true">→</span></Link>
          </div>
        : corp && app.sitesLoad === 'ok' ? <button className="primary" onClick={addSite}><Icon name="plus" size={18} /> 사업장 등록</button> : null}</div>
    </>
  );
}

/** 사업장을 고르지 않고 지역도 고르지 않았을 때: 내 사업장 전체를 한 문장으로 */
function Overview() {
  const app = useMapView();
  const [sp] = useSearchParams();
  const corp = app.me?.role === 'CORP';
  // 관리자가 아직 고객사를 고르지 않았으면 '사업장 0곳'이 아니라 고르기 전이라고 알린다(위쪽 '조회할 고객사를 고르세요')
  const noCustomer = app.me?.role === 'ADMIN' && customerId(sp.get('org')) == null;
  const list = app.sites;
  const done = list.filter(s => s.priorityFirst != null);
  const high = done.filter(s => s.locationLevel === 'HIGH').length;
  const first = done.reduce((a, s) => a + (s.priorityFirst ?? 0), 0);
  // 진단 결과가 없는 사업장 가운데 예전 진단이 있는 곳(다시 진단 필요)과 한 번도 안 한 곳(진단 전)을 따로 센다
  const old = list.filter(s => siteTone(s) === 'old').length;
  const before = list.filter(s => siteTone(s) === 'none').length;
  const rest = [old ? `다시 진단 필요 ${old}곳` : '', before ? `진단 전 ${before}곳` : ''].filter(Boolean).join(' · ');
  if (app.sitesLoad === 'loading') return <><div className="card-head"><h1>{corp ? '내 사업장' : '사업장'}</h1></div><div className="sk hero-sk" /></>;
  if (app.sitesLoad === 'failed') return (
    <>
      <div className="card-head"><h1>{corp ? '내 사업장' : '사업장'}</h1></div>
      <div className="notebox warn" role="alert"><span>사업장 목록을 불러오지 못했습니다.</span><button className="mini" onClick={() => app.reloadSites()}>다시 불러오기</button></div>
    </>
  );
  if (noCustomer) return (
    <div className="card-head"><h1>사업장</h1>
      <p>고객사를 고르면 그 기업의 사업장이 나옵니다.</p></div>
  );
  return (
    <>
      <div className="card-head"><h1>{corp ? '내 사업장' : '사업장'}</h1>
        {list.length === 0 && <p>지도에서 시군구나 읍면동을 선택하면 지역 자연 현황을, 사업장을 선택하면 주변 정보를 확인할 수 있습니다.</p>}</div>
      {list.length === 0
        ? <Hero big={0} unit="곳" say="등록된 사업장 없음" sub={corp ? '"사업장 등록"을 눌러 지도에서 위치를 지정하세요.' : undefined} />
        : done.length ? <Hero big={high} unit="곳" tone={high ? 'warn' : 'plain'}
            say="위치 민감도 '높음'인 사업장"
            sub={<>우선 확인 이슈 {first}건{rest ? ` · ${rest}` : ''}</>} />
        : old ? <Hero big={list.length} unit="곳" say="현재 정보로 진단이 필요한 사업장" sub={rest} />
        : <Hero big={list.length} unit="곳" say="진단 전 사업장" />}
    </>
  );
}

/** 사업장 목록(등록 순). 누르면 그 사업장으로 */
function SiteList() {
  const app = useMapView();
  const corp = app.me?.role === 'CORP';
  if (!app.sites.length) return null;
  return (
    <div className="sec">
      <div className="sec-h"><h3>사업장 {app.sites.length}곳</h3><small>등록 순</small></div>
      <div className="site-rows">{app.sites.map(x => (
        <button key={x.id} className="site-row" onClick={() => app.chooseSite(x.id)}>
          <span className="nm"><b>{x.name}</b><small>{shortRegion(x.regionName, app.sites.map(y => y.regionName)) ?? '행정동 경계 밖(해상 등)'}{!corp ? ` · ${x.orgName}` : ''}</small></span>
          <span className={`tone t-${siteTone(x)}`}><i />{siteIssueText(x)}{siteLocText(x) && <em className="tone-loc">· {siteLocText(x)}</em>}</span>
        </button>
      ))}</div>
    </div>
  );
}

/** 고른 사업장: 판정 한 문장 → 보호종 → 반경별 · 지역 요약 · 등록 값(펼쳐 보기) */
function SiteView() {
  const app = useMapView();
  const s = app.site!, d = app.detail, n = app.nearby;
  const corp = app.me?.role === 'CORP';
  const remove = () => app.ui.openModal(<ConfirmModal title="사업장 삭제" body={`${s.name} 사업장을 삭제할까요? 목록과 새 보고서에서 제외되며, 기존에 내보낸 보고서는 유지됩니다. 등록된 문서가 있으면 삭제할 수 없습니다.`} ok="삭제"
    onOk={async () => { try { await api.del(`/sites/${s.id}`); app.ui.toast('사업장을 삭제했습니다.'); app.chooseSite(null); await app.reloadSites(); } catch (e) { app.ui.fail(e); } }} />);
  const r = app.region && isSingleSiteRegion(app.region.codes, s.regionCode) ? app.region : null;
  return (
    <>
      <div className="card-head">
        <button className="back" onClick={() => app.chooseSite(null)}><Icon name="arrowLeft" size={16} />{corp ? '내 사업장' : '사업장'}</button>
        <h1>{s.name}</h1>
        {corp && d && <div className="row-acts" role="group" aria-label="사업장 관리"><button className="ghost sm" onClick={() => app.ui.openModal(<EditSiteModal s={d} onDone={app.reloadSites} />)}>수정</button>
          <button className="ghost sm" onClick={remove}>삭제</button></div>}
        <p>{s.regionName ?? '행정동 경계 밖'}{!corp ? ` · ${s.orgName}` : ''} · {s.industryCode ? `${s.industryName ?? ''} (${s.industryCode})` : '업종 입력 전'}</p>
      </div>
      {n ? <Judgement n={n} /> : app.nearbyFailed
        ? <div className="notebox warn" role="alert"><span>주변 집계를 불러오지 못했습니다.</span><button className="mini" onClick={app.retryNearby}>다시 불러오기</button></div>
        : <div className="sk hero-sk" />}
      <Species species={app.species} r={r} />
      {n && <details className="more"><summary>반경별 집계<small>{n.radiiM.map(x => x / 1000).join(' · ')} km</small><Icon name="chevron" size={16} /></summary>
        <div className="in"><RadiusTable n={n} /><Src source={n.sources.join(' · ')} confidence="MEDIUM" verification="PREDICTED" /></div></details>}
      {r && <details className="more"><summary>{r.name} 지역 요약<small>면적 · 고도 · 겹치는 보호지역</small><Icon name="chevron" size={16} /></summary>
        <div className="in"><RegionFacts r={r} /></div></details>}
      <details className="more"><summary>사업장 정보<small>위치 · 면적 · 업종</small><Icon name="chevron" size={16} /></summary>
        <div className="in">
          <div className="kvs plain">
            <div className="kv"><span>위치</span><b>{s.regionName ?? '행정동 경계 밖'} · {s.lat.toFixed(4)} N, {s.lng.toFixed(4)} E</b></div>
            <div className="kv"><span>사업장 면적</span><b>{s.areaHa != null ? `${s.areaHa.toLocaleString()} ha (${(s.areaHa / 100).toLocaleString(undefined, { maximumFractionDigits: 3 })} km²)` : '입력 전'}{s.hasBoundary ? ' · 영역 지정됨' : ''}</b></div>
            <div className="kv"><span>업종</span><b>{s.industryCode ? `${s.industryCode} ${s.industryName ?? ''}` : '입력 전'}</b></div>
            {s.activityNote && <div className="kv"><span>활동 내용</span><b>{s.activityNote}</b></div>}
          </div>
        </div></details>
    </>
  );
}

/** 민감지역 내 · 근접 판정: 안이면 내, 판정 반경 안이면 근접. 거리 · 사용한 반경 · 유형을 함께(기능명세 10행) */
function Judgement({ n }: { n: SiteNearby }) {
  const core = n.coreRadiusM / 1000;
  if (!n.sensitiveLayer) return <Hero big="—" say="민감지역 판정 자료 없음" sub="현재 자료로는 사업장이 민감지역 안에 있거나 가까운지 판단할 수 없습니다." />;
  const inside = n.sensitiveAreas.find(p => p.inside);
  const nearest = [...n.sensitiveAreas].sort((a, b) => a.distanceM - b.distanceM)[0];
  const near = !inside && nearest && nearest.distanceM <= n.coreRadiusM ? nearest : null;
  const verdict = inside ? '안' : near ? '근접' : '해당 없음';
  const pill = <span className={`pill-tone ${inside ? 'warn' : near ? 'good' : ''}`}><i />민감지역 {verdict} · 판정 반경 {core} km <Term k="민감지역 내·근접" /></span>;
  if (inside) return <Hero big="안" tone="warn" say="민감지역 내부" sub={<>{inside.name} · {inside.kindName}</>}>{pill}</Hero>;
  if (nearest) return (
    <Hero big={+(nearest.distanceM / 1000).toFixed(1)} unit="km" tone={near ? 'good' : 'plain'}
      say="가장 가까운 보호지역까지 거리" sub={<>{nearest.name} · {nearest.kindName}</>}>{pill}</Hero>
  );
  const maxR = Math.max(...n.radiiM) / 1000;
  return <Hero big="없음" say={<>반경 {maxR} km 내 등록된 민감지역</>} sub="현재 제공 자료 기준입니다.">{pill}</Hero>;
}

/** 보호종 사진 카드(기능명세 11행): 그 읍면동의 관측 기록에서 멸종위기 등급 순 상위 5종. 위치는 보여 주지 않는다 */
function Species({ species, r }: { species: SpeciesCard[]; r: RegionDetail | null }) {
  const app = useMapView();
  if (!r) return null;
  return (
    <div className="sec">
      <div className="sec-h"><h3>{r.name}에서 기록된 멸종위기종</h3><small>{species.length ? `등급순 · 상위 ${species.length}종` : ''}</small></div>
      {species.length ? <>
        <div className="sp-row">{species.map(sp => (
          <figure key={sp.ktsn} className="sp-card">
            <span className={`ph ${sp.photoUrl ? '' : 'noimg'}`} style={sp.photoUrl ? { backgroundImage: `url("${sp.photoUrl}")` } : undefined} {...infoHint(sp.photoCredit, '사진 출처')}>
              <span className={`gr ${sp.grade === 'I' ? 'g1' : ''}`}>{gradeLabel(sp.grade)}</span>
              {!sp.photoUrl && <span className="tg">사진 없음</span>}</span>
            <figcaption><b>{sp.koreanName ?? '보호종'}</b>
              <dl className="species-info">{sp.displayFields?.map(field => (
                <div key={field.key}><dt>{field.label}</dt><dd>{field.value ?? '데이터 없음'}</dd></div>
              ))}</dl></figcaption>
          </figure>
        ))}</div>
        {species.some(sp => sp.photoUrl) && <details className="credit photo-credit"><summary>사진 출처(위키미디어 공용)</summary>
          <ul>{species.filter(sp => sp.photoUrl).map(sp => (
            <li key={sp.ktsn}>{sp.koreanName ?? '보호종 사진'}: {sp.photoPage ? <a href={sp.photoPage} target="_blank" rel="noreferrer">{sp.photoCredit}</a> : sp.photoCredit}</li>
          ))}</ul></details>}
        {r.species.source && <Src source={[r.species.source, r.species.lastObservedYear ? `최근 기록 ${r.species.lastObservedYear}년` : null].filter(Boolean).join(' · ')} confidence={r.species.confidence} />}
      </> : app.speciesFailed
        ? <div className="empty-note" role="alert">불러오지 못했습니다. <button className="linkbtn" onClick={app.retryRegion}>다시 불러오기</button></div>
        : <><div className="empty-note">{r.species.dataAvailable ? '기록 없음' : '데이터 없음'}</div><p className="note">{r.species.note}</p></>}
    </div>
  );
}

/** 지역을 고르고 사업장은 고르지 않았을 때: 그 지역의 자연 현황(기능명세 8 · 11행) */
function RegionView({ r }: { r: RegionDetail }) {
  const app = useMapView();
  const prot = r.protectedAreas.filter(p => p.kind !== 'NATIONAL_PARK_3KM');
  const total = r.protectedTotal;
  const n = total?.designations ?? prot.length;
  return (
    <>
      {/* 사업장을 고른 채 다른 지역을 보는 중: 작업 대상은 그대로라는 것을 보이고, 바로 돌아갈 수 있게 한다 */}
      {app.site && <div className="work-site" role="status"><span>작업 중인 사업장</span><b>{app.site.name}</b>
        <button type="button" className="mini" onClick={app.focusSite}>사업장으로 돌아가기</button></div>}
      <div className="card-head">
        <span className="crumb">{r.codes.length > 1 ? `읍면동 ${r.codes.length}곳` : r.fullName.split(' ').join(' › ')}</span>
        <h1>{r.name} 자연 현황</h1>
      </div>
      {!r.protectedLayer
        ? <Hero big="—" say="보호지역 중첩 집계에 필요한 자료 없음" sub={`지역 면적 ${km2(r.areaKm2)} km²`} />
        : <Hero big={n} unit="건" tone={n ? 'good' : 'plain'}
            say={n ? <>{r.name}에 겹치는 보호지역</> : <>{r.name}에 겹치는 등록 보호지역</>}
            sub={<>면적 {km2(r.areaKm2)} km²{n ? ` · 겹친 면적 ${km2Row(total.overlapKm2)}` : ''}{r.elevation?.meanM != null ? ` · 평균 고도 ${Math.round(r.elevation.meanM)} m` : ''}</>} />}
      <Species species={app.species} r={r} />
      <details className="more" open><summary>지역 요약<small>면적 · 고도 · 겹치는 보호지역</small><Icon name="chevron" size={16} /></summary>
        <div className="in"><RegionFacts r={r} /></div></details>
    </>
  );
}

/** 지역 요약 칸과 겹치는 보호지역 목록 */
function RegionFacts({ r }: { r: RegionDetail }) {
  const prot = r.protectedAreas.filter(p => p.kind !== 'NATIONAL_PARK_3KM');
  const total = r.protectedTotal;
  const summed = prot.reduce((a, p) => a + p.overlapKm2, 0);
  return (
    <>
      <div className="facts">
        <div><b className="num">{km2(r.areaKm2)}</b><span>면적 km² · {r.codes.length > 1 ? `읍면동 ${r.codes.length}곳` : r.level === 'EMD' ? '읍면동' : r.level === 'SGG' ? '시군구' : '시도'}</span></div>
        <div><b className="num">{r.elevation?.meanM != null ? Math.round(r.elevation.meanM) : '-'}</b><span>평균 고도 m{r.elevation?.minM != null ? ` · ${m(r.elevation.minM)}–${m(r.elevation.maxM)}` : ' · 데이터 없음'}</span></div>
        <div><b className="num">{r.protectedLayer ? (total?.designations ?? prot.length) : '-'}</b><span>{r.protectedLayer ? '겹치는 보호지역 건' : '보호지역 데이터 없음'}</span></div>
        <div><b className="num">{r.species.endangeredCount || '-'}</b><span>{r.species.endangeredCount ? `보호종 관측 · Ⅰ급 ${r.species.grade1}종` : '보호종 기록 없음'}</span></div>
      </div>
      <Src source={`행정경계: ${sourceName(r.boundarySource)}${r.elevation ? ` · 고도: ${r.elevation.source}` : ''}`} confidence="HIGH" verification="VERIFIED" />
      {prot.length > 0 && <>
        <div className="plist">{prot.slice(0, 8).map(p => (
          <div key={p.id} className="prow"><span><b>{p.name}</b><small>{p.kindName}</small></span><em>{km2Row(p.overlapKm2)} · {p.shareOfRegion < 0.001 ? '0.1% 미만' : `${(p.shareOfRegion * 100).toFixed(1)}%`}</em></div>
        ))}</div>
        {prot.length > 8 && <p className="note">외 {prot.length - 8}건</p>}
        {total && summed - total.overlapKm2 >= 0.01 && <p className="note">같은 곳이 여러 제도로 지정된 경우가 있어, 합친 면적({km2(total.overlapKm2)} km²)은 목록 면적을 더한 값({km2(summed)} km²)보다 작습니다.</p>}
        <Src source={`${sourceName(prot[0].source)}${prot[0].asOf ? ` · ${prot[0].asOf} 기준` : ''}`} confidence="HIGH" verification="VERIFIED" />
      </>}
    </>
  );
}

/**
 * 분석 반경마다: 그 반경 안 보호지역 지정 건수 · 겹친 면적(합집합, 같은 곳을 두 번 세지 않음), 보호종 관측 기록 종 수(위치는 보여 주지 않음).
 * 작은 반경(speciesMinRadiusM 미만)의 종 수는 위치를 짐작하게 할 수 있어 내지 않는다. 기록이 없어도 '없음'이 아니라 '기록 없음'이다
 */
function RadiusTable({ n }: { n: SiteNearby }) {
  const spMin = n.speciesMinRadiusM;
  return (
    <>
      <table className="tbl compact radius-tbl">
        <thead><tr><th>반경</th><th className="r">보호지역 <Term k="반경별 집계" /></th><th className="r">겹친 면적</th><th className="r">보호종</th></tr></thead>
        <tbody>{n.radiiM.map(r => {
          const areas = n.protectedAreas.filter(p => p.distanceM <= r);
          const overlap = (n.protectedUnionM2[String(r)] ?? 0) / 1e6;
          const sp = n.species.find(x => x.radiusM === r);
          return (
            <tr key={r} className={r === n.coreRadiusM ? 'judge-row' : ''}>
              <td className="num">{r / 1000} km{r === n.coreRadiusM ? ' (판정)' : ''}</td>
              <td className="num r">{n.protectedLayer ? `${areas.length}건` : '데이터 없음'}</td>
              <td className="num r">{n.protectedLayer && overlap ? km2Row(overlap) : '-'}</td>
              <td className="num r">{r < spMin ? '표시 안 함' : !n.speciesLayer ? '데이터 없음'
                : sp && sp.total ? `${sp.total}종${sp.grade1 ? ` (Ⅰ급 ${sp.grade1})` : ''}` : '기록 없음'}</td>
            </tr>
          );
        })}</tbody>
      </table>
    </>
  );
}
