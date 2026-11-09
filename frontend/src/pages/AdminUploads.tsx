// 관리자 업로드 분석 검토(#158). 관리자는 일반 보고서 경로(/report)에 들어가지 않으므로, 보고서 권한을 넓히지 않고
// 이 전용 화면에서 업로드 번호로 PDF 분석 화면(PdfAnalysisPanel)을 연다.
// - 업로드 목록 API 가 아직 없어 번호를 직접 넣는다. 번호 · 원문은 주소나 브라우저 저장소에 남기지 않는다.
// - 고를 수 있는 지표는 그 파일의 이전 실행 지표뿐이다(관리자용 활성 지표 목록 API 가 없음).
// - 근거 입력 폼이 없으므로 '근거 입력에 사용' 은 없다. 범위 검토 · 등록과 이력 조회 · 재시도만 한다.

import { useState, type FormEvent } from 'react';
import { useAuth } from '../lib/auth';
import { PdfAnalysisPanel } from './PdfAnalysisPanel';
import { usePageTitle } from './usePageTitle';
import '../styles/projects.css';
import '../styles/admin.css';

const positive = (text: string): number | null => {
  const t = text.trim();
  if (!/^\d+$/.test(t)) return null;
  const n = Number(t);
  return Number.isSafeInteger(n) && n > 0 ? n : null;
};

export function AdminUploads() {
  usePageTitle('업로드 분석 검토');
  const { me } = useAuth();
  const [uploadText, setUploadText] = useState('');
  const [siteText, setSiteText] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [open, setOpen] = useState<{ uploadId: number; siteId: number | null } | null>(null);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    const uploadId = positive(uploadText);
    const siteId = siteText.trim() ? positive(siteText) : null;
    if (uploadId == null) return setError('업로드 번호를 1 이상의 정수로 넣어 주세요.');
    if (siteText.trim() && siteId == null) return setError('사업장 번호는 비우거나 1 이상의 정수로 넣어 주세요.');
    setError(null);
    setOpen({ uploadId, siteId });
  };

  return (
    <section className="page projects">
      <h1 className="page-title">업로드 분석 검토</h1>
      <p className="page-desc">
        업로드 번호로 PDF 분석 이력과 근거 후보를 확인하고, OCR 로 대조된 범위를 원문과 비교해 등록합니다.
        사업장별 지표의 범위를 등록하려면 사업장 번호도 넣어 주세요.
      </p>
      <form className="projects-card" onSubmit={submit} noValidate>
        <div className="field">
          <label htmlFor="admin-upload-id">업로드 번호</label>
          <input id="admin-upload-id" className="inp" inputMode="numeric" autoComplete="off" value={uploadText}
            aria-invalid={!!error} onChange={e => setUploadText(e.target.value)} />
        </div>
        <div className="field">
          <label htmlFor="admin-site-id">사업장 번호 <small>선택</small></label>
          <input id="admin-site-id" className="inp" inputMode="numeric" autoComplete="off" value={siteText}
            onChange={e => setSiteText(e.target.value)} />
        </div>
        {error && <p className="form-error" role="alert">{error}</p>}
        <div className="form-btns"><button type="submit" className="btn primary">열기</button></div>
      </form>
      {open && <div className="projects-card">
        <PdfAnalysisPanel key={`${open.uploadId}:${open.siteId ?? 'org'}`} uploadId={open.uploadId} role={me?.role}
          siteId={open.siteId} />
      </div>}
    </section>
  );
}
