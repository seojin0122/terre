// #81의 응답을 표시만 한다. 점수·우선순위·신뢰도를 프런트에서 추론하지 않는다.
import { useId, useState } from 'react';
import { Modal } from '../components/Modal';
import { DIAGNOSIS_TEXT as T, ISSUE_GROUP_NAME, PRESSURE_LEVEL_NAME } from '../copy/diagnosis';
import { readDiagnosisIssues, type IssueView } from '../lib/diagnosisIssues';

function IssueCard({ issue, onInquiry }: { issue: IssueView; onInquiry: () => void }) {
  if (issue.locked) return (
    <li className="dg-issue dg-issue-locked">
      <div className="dg-issue-head"><b><span aria-hidden="true">🔒 </span>{T.issueLocked}</b></div>
      <p className="hint">{T.issueRestricted}</p>
      <div><button type="button" className="mini primary" onClick={onInquiry}>{T.issueInquiry}</button></div>
    </li>
  );
  const level = issue.pressureLevel;
  const levelName = level && Object.hasOwn(PRESSURE_LEVEL_NAME, level)
    ? issue.pressureLevelLabel ?? PRESSURE_LEVEL_NAME[level as keyof typeof PRESSURE_LEVEL_NAME]
    : T.issuePressureUnknown;
  const confidence = issue.verification === 'VERIFIED' ? 'Verified'
    : issue.verification === 'PREDICTED' ? 'Potential' : T.issueConfidenceUnknown;
  return (
    <li className="dg-issue">
      <div className="dg-issue-head">
        <h4>{issue.name}</h4>
        <span className={`dg-confidence ${issue.verification === 'VERIFIED' ? 'verified' : ''}`}>{confidence}</span>
      </div>
      <div className="dg-issue-meta">
        <span>{T.issuePressure}: <b>{levelName}</b></span>
        {issue.noLocation === true && <span className="lvb nd">{T.issueNoLocation}</span>}
        {issue.noLocation === null && <span>{T.issueLocationUnknown}</span>}
      </div>
      {issue.locationNote && <p className="hint">{issue.locationNote}</p>}
      <p className="dg-evidence-title">{T.issueEvidence}</p>
      {issue.evidence.length > 0
        ? <ul className="dg-evidence">{issue.evidence.map((line, index) => <li key={index}>{line}</li>)}</ul>
        : <p className="hint">{T.issueEvidenceMissing}</p>}
    </li>
  );
}

export function DiagnosisIssues({ issues }: { issues: unknown }) {
  const headingId = useId();
  const [inquiryOpen, setInquiryOpen] = useState(false);
  const result = readDiagnosisIssues(issues);
  return (
    <section className="dg-card dg-result dg-issues" aria-labelledby={headingId}>
      <h2 id={headingId}>{T.issuesTitle}</h2>
      {result.state === 'unavailable' ? <p className="hint">{T.issuesUnavailable}</p>
        : result.state === 'empty' ? <p className="hint">{T.issuesEmpty}</p>
          : <>
            <p className="hint">{T.issuesHint}</p>
            {result.invalidCount > 0 && <p className="notebox warn" role="status">{T.issuesIncomplete}</p>}
            {result.groups.map(group => (
              <section key={group.code} className={`dg-issue-group dg-group-${group.code.toLowerCase()}`}>
                <h3>{ISSUE_GROUP_NAME[group.code]} <span>{T.issuesCount(group.items.length)}</span></h3>
                <ul className="dg-issue-list">{group.items.map(issue => <IssueCard key={issue.key} issue={issue} onInquiry={() => setInquiryOpen(true)} />)}</ul>
              </section>
            ))}
            {result.groups.length > 0 && <p className="hint">{T.issueConfidenceHint}</p>}
          </>}
      {inquiryOpen && (
        <Modal title={T.issueInquiry} onClose={() => setInquiryOpen(false)}>
          <p>{T.issueInquiryUnavailable}</p>
          <div><button type="button" className="mini" onClick={() => setInquiryOpen(false)}>{T.issueInquiryClose}</button></div>
        </Modal>
      )}
    </section>
  );
}
