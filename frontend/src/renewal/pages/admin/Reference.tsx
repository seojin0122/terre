// 관리자: 기준 자료 현황. 무엇이 적용 중인지, 바꾸면 무엇이 달라지고 무엇이 남는지, 화면에서 바꿀 수 있는지를 한곳에서 본다.
// 공시 기준 등록 · 수정은 공시 기준 화면 하나에서 한다(예전에는 이 화면 아래쪽에도 있었다).

import { useState } from 'react';
import { Link } from 'react-router';
import { api } from '../../lib/api';
import { useLoad } from '../../lib/useLoad';
import { PageHead } from '../../layout/Shell';
import { Loading } from '../../components/Common';
import { Icon } from '../../components/Icon';

interface ReferenceItem {
  code: string; name: string; group: 'REFERENCE' | 'SPATIAL' | 'EXTERNAL'; state: 'ACTIVE' | 'EMPTY' | 'NOT_CONNECTED';
  source: string | null; version: string | null; refDate: string | null; appliedAt: string | null; registeredAt: string | null; rows: number | null;
  change: 'FILE' | 'SETTING' | 'CODE'; changeNote: string; preservation: string; usage: { current: number; older: number } | null;
}

const GROUPS: { key: ReferenceItem['group']; title: string }[] = [
  { key: 'REFERENCE', title: '내부 기준표' }, { key: 'SPATIAL', title: '공간 · 생물 자료' }, { key: 'EXTERNAL', title: '외부 서비스' },
];
const STATE_NAME: Record<ReferenceItem['state'], string> = { ACTIVE: '사용 중', EMPTY: '자료 없음', NOT_CONNECTED: '연결 안 됨' };
const CHANGE_NAME: Record<ReferenceItem['change'], string> = { FILE: '화면에서 파일 교체', SETTING: '화면에서 설정 변경', CODE: '개발팀이 반영' };
const SCREEN: Record<string, string> = { INDUSTRY_PRESSURE: '/admin/tables', ISSUE_ACTIVITY: '/admin/tables', FRAMEWORK_INDICATOR: '/admin/frameworks', ISIC5_MAPPING: '/admin/tables#isic5', PROTECTED_AREA: '/admin/layers' };

export function AdminReference() {
  const status = useLoad(() => api.get<ReferenceItem[]>('/admin/reference-status'));
  if (!status.data) return <Loading error={status.error} />;
  return (
    <div className="page reference-page">
      <PageHead title="기준 자료" desc="서비스가 쓰는 기준 자료의 출처 · 버전 · 적용 시점입니다. 새 자료를 적용해도 이미 한 진단과 내보낸 보고서는 그대로 남습니다." />
      {GROUPS.map(g => (
        <section key={g.key} className="card">
          <div className="card-h"><h2>{g.title}</h2></div>
          <div className="ref-cols" aria-hidden="true"><span>자료</span><span>적용 버전 · 기준일</span><span>바꾸는 방법</span><span>최신 진단에 쓴 사업장</span><span /></div>
          {status.data!.filter(i => i.group === g.key).map(i => <ReferenceRow key={i.code} item={i} />)}
        </section>
      ))}
    </div>
  );
}

function ReferenceRow({ item: i }: { item: ReferenceItem }) {
  const [open, setOpen] = useState(false);
  const stamp = [i.version, i.refDate && `기준일 ${i.refDate}`].filter(Boolean).join(' · ') || '버전 기록 없음';
  const at = (v: string) => v.slice(0, 16).replace('T', ' ');
  return (
    <div className={`ref-row ${open ? 'open' : ''}`}>
      <button className="ref-row-h" aria-expanded={open} aria-label={`${i.name} 자세히 ${open ? '접기' : '보기'}`} onClick={() => setOpen(v => !v)}>
        <span className="ref-name"><b>{i.name}</b><small className={`ref-state s-${i.state}`}><i />{STATE_NAME[i.state]}{i.rows != null ? ` · ${i.rows.toLocaleString()}건` : ''}</small></span>
        <span>{stamp}{(i.appliedAt ?? i.registeredAt) && <small className="muted"><br />{i.appliedAt ? `${at(i.appliedAt)} 적용` : `${at(i.registeredAt!)} 등록`}</small>}</span>
        <span>{CHANGE_NAME[i.change]}</span>
        <span className="num">{i.usage ? <>{i.usage.current}곳{i.usage.older > 0 && <b className="ref-older"> · 이전 버전 {i.usage.older}곳</b>}</> : <span className="muted">해당 없음</span>}</span>
        <Icon name="chevron" size={16} />
      </button>
      {open && <dl className="ref-detail">
        {i.source && <div><dt>출처</dt><dd>{i.source}</dd></div>}
        <div><dt>바꾸는 방법</dt><dd>{i.changeNote}{SCREEN[i.code] && <> <Link className="linkbtn" to={SCREEN[i.code]}>화면으로 이동</Link></>}</dd></div>
        <div><dt>과거 결과</dt><dd>{i.preservation}</dd></div>
      </dl>}
    </div>
  );
}
