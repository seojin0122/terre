import { useState } from 'react';
import { api, ApiError } from '../../lib/api';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { Empty, Spinner } from '../../components/Common';
import '../../styles/industry-mapping.css';

interface MappingCounts {
  rowCount: number; industryCount: number; candidateCount: number; autoMappedCount: number; requiresActivityDetailCount: number;
}
interface MappingCheck extends MappingCounts {
  applied: boolean; versionId: number | null; label: string; fileSha256: string; errors: string[]; warnings: string[];
}
interface MappingVersion extends MappingCounts {
  id: number; label: string; fileName: string; fileSha256: string; uploadedAt: string; active: boolean; sources: Record<string, string>;
}

/** 국제 업종 연계만 관리한다. 업종·발전원 압력표를 올리는 기능과 분리한다. */
export function Isic5Mappings() {
  const ui = useUI();
  const versions = useLoad(() => api.get<MappingVersion[]>('/admin/isic5-mappings/versions'));
  const [file, setFile] = useState<File | null>(null);
  const [label, setLabel] = useState('');
  const [result, setResult] = useState<MappingCheck | null>(null);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const send = async (apply: boolean, selected = file) => {
    if (!selected) return;
    setBusy(true); setFailure(null);
    try {
      const form = new FormData(); form.append('file', selected);
      if (label.trim()) form.append('label', label.trim());
      const value = await api.upload<MappingCheck>(`/admin/isic5-mappings?apply=${apply}`, form);
      setResult(value);
      if (value.applied) {
        setFile(null); setLabel(''); versions.reload();
        ui.toast('ISIC Rev.5 연계 버전을 적용했습니다');
      }
    } catch (e) {
      setResult(null); setFailure(e instanceof ApiError ? e.message : '연계 자료를 확인하지 못했습니다.');
    } finally { setBusy(false); }
  };
  const activate = async (version: MappingVersion) => {
    setBusy(true); setFailure(null);
    try {
      await api.post<MappingVersion>(`/admin/isic5-mappings/${version.id}/activate`);
      versions.reload(); ui.toast(`${version.label} 연계 버전을 적용했습니다`);
    } catch (e) { setFailure(e instanceof ApiError ? e.message : '연계 버전을 적용하지 못했습니다.'); }
    finally { setBusy(false); }
  };
  return <section className="card isic5-admin" id="isic5">
    <div className="card-h"><h2>국제 업종 연계 <small>· KSIC Rev.11 → ISIC Rev.5</small></h2></div>
    <p className="note">KSIC 업종에 연결할 ISIC Rev.5 코드와 명칭을 관리합니다. 업종과 발전원의 압력 값 및 ENCORE 연결 근거는 기존 대조표를 유지합니다.</p>
    <div className="tbl-up">
      <input className="inp" aria-label="ISIC5 연계 버전 이름" placeholder="연계 버전 이름(선택)" value={label} maxLength={100} disabled={busy} onChange={e => setLabel(e.target.value)} />
      <label className={`ghost file-pick${busy ? ' disabled' : ''}`}><input type="file" hidden accept=".xlsx" disabled={busy}
        onChange={e => { const selected = e.target.files?.[0] ?? null; setFile(selected); setResult(null); setFailure(null); if (selected) send(false, selected); e.target.value = ''; }} />
        {file ? file.name : 'ISIC5 연계 파일 선택'}</label>
      {file && !busy && <button className="ghost" onClick={() => send(false)}>다시 확인</button>}
      {busy && <span className="muted"><Spinner />처리 중…</span>}
    </div>
    {failure && <p className="form-error" role="alert">{failure}</p>}
    {result && <div className={`tbl-check ${result.errors.length ? 'bad' : 'ok'}`}>
      <b>{result.applied ? `${result.label} 버전을 적용했습니다` : result.errors.length ? `오류 ${result.errors.length}개: 파일을 수정하세요` : '연계 자료 확인 완료. 적용할 수 있습니다.'}</b>
      <p>KSIC: {result.industryCount.toLocaleString()}개, 원본 연계행: {result.rowCount.toLocaleString()}개, 중복 제외 후보 연결: {result.candidateCount.toLocaleString()}개</p>
      <p>자동 연결: {result.autoMappedCount.toLocaleString()}개, 사업활동 확인 필요: {result.requiresActivityDetailCount.toLocaleString()}개</p>
      {result.errors.length > 0 && <ul>{result.errors.map((v, i) => <li key={i}>{v}</li>)}</ul>}
      {result.warnings.length > 0 && <ul className="warn">{result.warnings.map((v, i) => <li key={i}>{v}</li>)}</ul>}
      {file && !result.applied && !result.errors.length && <div className="btns">
        <button className="ghost" disabled={busy} onClick={() => { setFile(null); setResult(null); }}>취소</button>
        <button className="primary" disabled={busy} onClick={() => send(true)}>연계 버전 적용</button>
      </div>}
    </div>}
    <p className="note">후보가 하나면 자동 연결합니다. 여러 개면 후보 전체를 유지하고 실제 사업활동 확인 전에는 최종 코드를 정하지 않습니다.</p>
    <div className="lbl">ISIC5 연계 버전 이력</div>
    {versions.error && <p className="form-error" role="alert">버전 이력을 불러오지 못했습니다. {versions.error}<button className="linkbtn" onClick={versions.reload}>다시 불러오기</button></p>}
    {!versions.data ? (!versions.error && <p className="muted">버전 이력 불러오는 중…</p>) : versions.data.length ? <table className="tbl">
      <thead><tr><th>버전 / 상태</th><th>파일 / 출처</th><th>KSIC 수 / 확인 필요</th><th>등록 일시</th><th /></tr></thead>
      <tbody>{versions.data.map(v => <tr key={v.id}>
        <td><b>{v.label}</b><br /><span className={`st${v.active ? ' done' : ''}`}>{v.active ? '적용 중' : '이전 버전'}</span></td>
        <td className="version-file"><small>{v.fileName}</small><details className="credit"><summary>출처와 파일 지문</summary>
          <ul>{Object.entries(v.sources).map(([k, value]) => <li key={k}>{value}</li>)}</ul><small>SHA-256 {v.fileSha256}</small>
        </details></td>
        <td>{v.industryCount.toLocaleString()}개 / {v.requiresActivityDetailCount.toLocaleString()}개</td>
        <td><small>{v.uploadedAt.slice(0, 16).replace('T', ' ')}</small></td>
        <td>{!v.active && <button className="mini" disabled={busy} onClick={() => activate(v)}>이 버전 적용</button>}</td>
      </tr>)}</tbody>
    </table> : <Empty icon="file" title="적용된 ISIC5 연계 자료가 없습니다" desc="연계 파일을 선택해 내용을 확인한 뒤 적용하세요." />}
  </section>;
}
