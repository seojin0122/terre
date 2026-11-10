// 사업장 고르기: 진단 · 액션 · 보고서 화면 위쪽. 고른 사업장은 주소(?site=)에 남겨 메뉴를 옮겨도 그대로 쓴다.
// 컨설턴트는 모든 고객사의 사업장을 고객사별로 묶어 보여 준다.

import { useSearchParams } from 'react-router';
import { api, type Site } from '../lib/api';
import { useAuth } from '../lib/auth';
import { siteStatusText } from '../lib/format';
import { useLoad } from '../lib/useLoad';
import { clearJourney } from '../lib/journey';

/** 사업장 목록과 고른 사업장(?site=, 없으면 첫 사업장) */
export function useSites() {
  const [sp, setSp] = useSearchParams();
  const list = useLoad(() => api.get<Site[]>('/sites'));
  const wanted = Number(sp.get('site'));
  const sites = list.data ?? [];
  const site = sites.find(s => s.id === wanted) ?? (sp.get('org') ? sites.find(s => String(s.orgId) === sp.get('org')) : sites[0]) ?? null;
  const choose = (id: number) => setSp(p => {
    if (p.get('site') !== String(id)) clearJourney(p);
    p.set('site', String(id));
    const s = sites.find(x => x.id === id);
    if (s) {
      // 보고서 범위는 그 기업 안에서만 뜻이 있다
      if (p.get('org') !== String(s.orgId)) p.delete('scopeSite');
      p.set('org', String(s.orgId));
    }
    return p;
  });
  return { list, sites, site, choose };
}

export function SitePicker({ sites, site, onChoose }: { sites: Site[]; site: Site | null; onChoose: (id: number) => void }) {
  const { me } = useAuth();
  const staff = me?.role !== 'CORP';
  const orgs = [...new Map(sites.map(s => [s.orgId, s.orgName])).entries()];
  return (
    <label className="site-pick">
      <span>사업장</span>
      <select className="sel" value={site?.id ?? ''} onChange={e => onChoose(Number(e.target.value))}>
        {staff ? orgs.map(([id, name]) => (
          <optgroup key={id} label={name}>
            {sites.filter(s => s.orgId === id).map(s => <option key={s.id} value={s.id}>{s.name} · {siteStatusText(s)}</option>)}
          </optgroup>
        )) : sites.map(s => <option key={s.id} value={s.id}>{s.name} · {siteStatusText(s)}</option>)}
      </select>
    </label>
  );
}
