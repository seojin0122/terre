// 관리자: 레이어 설정(기능명세 33행). 레이어 하나 = 보호지역 종류 하나.
// GeoJSON(20MB 이하)을 올리고 이름 · 표시 색 · 순서 · 기본 켜짐 · 공개 여부와 민감지역 유형 · 출처 · 기준일을 정한다.
// 새로 올린 레이어는 공개 전으로 만들어지고, 공개한 레이어만 지도 · 지역 요약 · 반경 집계 · 진단에 쓰인다

import { useState } from 'react';
import { api } from '../../lib/api';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { PageHead } from '../../layout/Shell';
import { ConfirmModal } from '../../components/Modals';
import { Loading, Spinner } from '../../components/Common';

interface LayerRow {
  code: string; name: string; color: string; sort: number; defaultOn: boolean; isPublic: boolean; sensitiveArea: boolean;
  sensitiveType: string | null; source: string | null; refDate: string | null; features: number; fileName: string | null;
  registeredBy: string | null; registeredAt: string | null; uploaded: boolean;
}
type Edit = Partial<Omit<LayerRow, 'code' | 'features' | 'fileName' | 'registeredBy' | 'registeredAt' | 'uploaded'>>;

const TYPE_HINT = 'GRI 101 Table 1 유형(예: 보호지역)';

export function AdminLayers() {
  const { data, error, reload } = useLoad(() => api.get<LayerRow[]>('/admin/layers'));
  if (!data) return <Loading error={error} />;
  return (
    <div className="page">
      <PageHead title="레이어 설정" desc="보호지역 레이어의 공개 여부와 표시 방식을 설정합니다. 공개한 레이어만 지도, 지역 요약, 사업장 반경 집계와 민감지역 판정에 사용합니다. 행정경계와 고도는 별도의 기본 레이어입니다." />
      <NewLayer onDone={reload} nextSort={Math.max(0, ...data.map(l => l.sort)) + 10} />
      <section className="card">
        <div className="card-h"><h2>레이어 <small>표시 순서가 작을수록 지도 목록의 위에 표시됩니다</small></h2></div>
        <div className="layer-rows">{data.map(l => <LayerItem key={l.code} l={l} onChange={reload} />)}</div>
        <p className="note">민감지역 유형은 GRI 101 Table 1 기준으로 적습니다.</p>
      </section>
    </div>
  );
}

function LayerItem({ l, onChange }: { l: LayerRow; onChange: () => void }) {
  const ui = useUI();
  const [e, setE] = useState<Edit>({});
  const [busy, setBusy] = useState(false);
  const v = { ...l, ...e };
  const dirty = Object.keys(e).length > 0;
  const save = async () => {
    setBusy(true);
    try { await api.put(`/admin/layers/${l.code}`, e); ui.toast(`${v.name} 레이어를 저장했습니다`); setE({}); onChange(); }
    catch (err) { ui.fail(err); } finally { setBusy(false); }
  };
  const replace = async (f: File) => {
    const form = new FormData();
    form.append('file', f);
    setBusy(true);
    try { const r = await api.upload<LayerRow>(`/admin/layers/${l.code}/file`, form); ui.toast(`${r.name}의 도형 파일을 교체했습니다: ${r.features.toLocaleString()}개`); onChange(); }
    catch (err) { ui.fail(err); } finally { setBusy(false); }
  };
  const remove = () => ui.openModal(<ConfirmModal title="레이어 삭제" body={`${l.name} 레이어와 도형 ${l.features.toLocaleString()}개를 삭제할까요? 이전 진단 기록은 유지됩니다.`} ok="레이어 삭제"
    onOk={async () => { try { await api.del(`/admin/layers/${l.code}`); ui.toast('레이어를 삭제했습니다'); onChange(); } catch (err) { ui.fail(err); } }} />);
  return (
    <div className={`layer-row ${v.isPublic ? '' : 'off'}`}>
      <div className="layer-main">
        <input type="color" value={v.color} aria-label="표시 색" onChange={x => setE({ ...e, color: x.target.value })} />
        <input className="inp" value={v.name} aria-label="레이어 이름" onChange={x => setE({ ...e, name: x.target.value })} />
        <input className="inp num" type="number" value={v.sort} aria-label="순서" data-hint="순서(작을수록 위)" onChange={x => setE({ ...e, sort: Number(x.target.value) })} />
        <span className="muted nowrap">도형 {l.features.toLocaleString()}개</span>
      </div>
      <div className="layer-props">
        <label className="chk"><input type="checkbox" checked={v.isPublic} onChange={x => setE({ ...e, isPublic: x.target.checked })} />공개</label>
        <label className="chk"><input type="checkbox" checked={v.defaultOn} onChange={x => setE({ ...e, defaultOn: x.target.checked })} />기본 표시</label>
        <label className="chk"><input type="checkbox" checked={v.sensitiveArea} onChange={x => setE({ ...e, sensitiveArea: x.target.checked })} />민감지역 판정에 사용</label>
        <input className="inp" value={v.sensitiveType ?? ''} placeholder={TYPE_HINT} aria-label="민감지역 유형" onChange={x => setE({ ...e, sensitiveType: x.target.value })} />
        <input className="inp" value={v.source ?? ''} placeholder="출처" aria-label="출처" onChange={x => setE({ ...e, source: x.target.value })} />
        <input className="inp" type="date" value={v.refDate ?? ''} aria-label="기준일" onChange={x => setE({ ...e, refDate: x.target.value })} />
      </div>
      <div className="layer-foot">
        <small className="muted">{l.uploaded ? `${l.fileName} · ${l.registeredBy ?? '-'} · ${l.registeredAt?.slice(0, 16) ?? ''}` : '기본 레이어'}</small>
        <span className="btns">
          {busy && <Spinner />}
          <label className="mini file-pick"><input type="file" hidden accept=".geojson,.json" onChange={x => { const f = x.target.files?.[0]; if (f) replace(f); x.target.value = ''; }} />도형 파일 교체</label>
          {l.uploaded && <button className="mini" onClick={remove}>삭제</button>}
          {dirty && <><button className="mini" onClick={() => setE({})}>변경 취소</button><button className="primary sm" disabled={busy} onClick={save}>저장</button></>}
        </span>
      </div>
    </div>
  );
}

function NewLayer({ onDone, nextSort }: { onDone: () => void; nextSort: number }) {
  const ui = useUI();
  const [file, setFile] = useState<File | null>(null);
  const [f, setF] = useState({ name: '', color: '#7a5af8', sensitiveArea: true, sensitiveType: '', source: '', refDate: '', nameField: '' });
  const [busy, setBusy] = useState(false);
  const send = async () => {
    if (!file || !f.name.trim()) return;
    const form = new FormData();
    form.append('file', file);
    Object.entries(f).forEach(([k, val]) => { if (String(val).trim() !== '') form.append(k, String(val)); });
    setBusy(true);
    try {
      const r = await api.upload<LayerRow>('/admin/layers', form);
      ui.toast(`${r.name} 레이어를 등록했습니다(도형 ${r.features.toLocaleString()}개, 비공개). 내용을 확인한 뒤 공개로 변경하세요`);
      setFile(null); setF({ ...f, name: '', sensitiveType: '', source: '', refDate: '', nameField: '' }); onDone();
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return (
    <section className="card">
      <div className="card-h"><h2>레이어 등록 <small>GeoJSON 20MB 이하, 경위도(WGS84)</small></h2></div>
      <p className="note" style={{ marginTop: 0 }}>면(Polygon 또는 MultiPolygon) 도형만 등록할 수 있습니다. SHP 파일은 GeoJSON으로 변환하세요. 새 레이어는 비공개로 등록되며, 표시 순서는 맨 뒤({nextSort})입니다.</p>
      <div className="layer-new">
        <label className="ghost file-pick"><input type="file" hidden accept=".geojson,.json" onChange={e => { setFile(e.target.files?.[0] ?? null); e.target.value = ''; }} />
          {file ? file.name : 'GeoJSON 파일 선택'}</label>
        <input className="inp" value={f.name} placeholder="레이어 이름(필수)" onChange={e => setF({ ...f, name: e.target.value })} />
        <input type="color" value={f.color} aria-label="표시 색" onChange={e => setF({ ...f, color: e.target.value })} />
        <input className="inp" value={f.nameField} placeholder="도형 이름 필드(비우면 name, 이름, 명칭)" onChange={e => setF({ ...f, nameField: e.target.value })} />
        <label className="chk"><input type="checkbox" checked={f.sensitiveArea} onChange={e => setF({ ...f, sensitiveArea: e.target.checked })} />민감지역 판정에 사용</label>
        <input className="inp" value={f.sensitiveType} placeholder={TYPE_HINT} onChange={e => setF({ ...f, sensitiveType: e.target.value })} />
        <input className="inp" value={f.source} placeholder="출처(기관명, 자료명)" onChange={e => setF({ ...f, source: e.target.value })} />
        <input className="inp" type="date" value={f.refDate} aria-label="기준일" onChange={e => setF({ ...f, refDate: e.target.value })} />
        <button className="primary" disabled={busy || !file || !f.name.trim()} onClick={send}>{busy ? <Spinner /> : null}레이어 등록</button>
      </div>
    </section>
  );
}
