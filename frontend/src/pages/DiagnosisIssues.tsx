import { Term } from '../components/Term';
// 완성본의 IssueGroups/IssueCard 표시 규칙. 계산·순위는 서버 값을 사용한다.
import { useId, useState, type ReactNode } from 'react';
import { Modal } from '../components/Modal';
import { DIAGNOSIS_TEXT as T, ISSUE_GROUP_NAME, PRESSURE_LEVEL_NAME } from '../copy/diagnosis';
import { readDiagnosisIssues, type IssueView } from '../lib/diagnosisIssues';

function IssueCard({ issue, detailLocked, onInquiry, action }: { issue: IssueView; detailLocked: boolean; onInquiry: () => void; action?: ReactNode }) {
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
    <li className="dg-issue iss">
      <div className="dg-issue-head iss-t">
        <h4>{issue.name}</h4>
        <span className="chips">
        {level && <span>압력 <b className={`lvb ${({ VH: 'vh', H: 'hi', M: 'mid', L: 'lo', VL: 'vl', NA: 'na', ND: 'nd' } as Record<string, string>)[level] ?? 'nd'}`}>{levelName}</b></span>}
        {issue.noLocation === true && <span className="lvb nd">{T.issueNoLocation}</span>}
        <span className={`dg-confidence vtag ${issue.verification === 'VERIFIED' ? 'verified v' : 'p'}`}>{confidence}</span><Term name={confidence} />
        </span>
      </div>
      {issue.evidence.length > 0
        ? <ul className="dg-evidence ev-lines">{issue.evidence.map((line, index) => <li key={index}>{line}</li>)}</ul>
        : detailLocked && <p className="hint">{T.issueDetailsRestricted}</p>}
      {action}
    </li>
  );
}

export function DiagnosisIssues({ issues, detailLocked = false, renderAction, title = T.issuesTitle }: { issues: unknown; detailLocked?: boolean; renderAction?: (issue: IssueView) => ReactNode; title?: string }) {
  const headingId = useId();
  const [inquiryOpen, setInquiryOpen] = useState(false);
  const result = readDiagnosisIssues(issues);
  return (
    <section className="card dg-card dg-result dg-issues" id="diagnosis-issues" aria-labelledby={headingId}>
      <div className="card-h"><h2 id={headingId}>{title}</h2></div>
      {result.state === 'unavailable' ? <p className="hint">{T.issuesUnavailable}</p>
        : result.state === 'empty' ? <p className="hint">{T.issuesEmpty}</p>
          : <>
            {result.invalidCount > 0 && <p className="notebox warn" role="status">{T.issuesIncomplete}</p>}
            {result.state === 'legacy' ? (
              <ul className="dg-evidence dg-legacy-issues">{result.legacyItems?.map(issue => <li key={issue.key}>{issue.name}</li>)}</ul>
            ) : (
              <>
                {result.groups.map(group => (
                  <section key={group.code} className={`dg-issue-group dg-group-${group.code.toLowerCase()}`}>
                    <h3>{ISSUE_GROUP_NAME[group.code]} <span>{T.issuesCount(group.items.length)}</span></h3>
                    <ul className="dg-issue-list">{group.items.map(issue => <IssueCard key={issue.key} issue={issue} detailLocked={detailLocked} onInquiry={() => setInquiryOpen(true)} action={!issue.locked && issue.code ? renderAction?.(issue) : undefined} />)}</ul>
                  </section>
                ))}
                {result.groups.length > 0 && <p className="hint">{T.issueConfidenceHint}</p>}
                {detailLocked && result.groups.length > 0 && <div>
                  <p className="hint">{T.issueDetailsRestricted}</p>
                  <button type="button" className="mini primary" onClick={() => setInquiryOpen(true)}>{T.issueInquiry}</button>
                </div>}
              </>
            )}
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
