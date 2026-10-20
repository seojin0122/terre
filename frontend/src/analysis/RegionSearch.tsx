// 위쪽 검색줄: 시군구 · 읍면동 이름으로 찾아 그 지역으로 옮기고, 고른 지역을 옆에 보여 준다(기능명세 6행)

import { RegionSearchBox } from './RegionSearchBox';
import { useMapView } from './scene';

export function RegionSearch() {
  const s = useMapView();
  const r = s.region;
  return (
    <div className="rsearch">
      <RegionSearchBox label="행정구역 검색" placeholder="시군구 · 읍면동 이름으로 찾기" onPick={h => s.selectRegion(h, s.multi)} />
      {r && (
        <span className="rsearch-picked">
          <b>{r.fullName}</b>
          <button type="button" aria-label="고른 지역 지우기" onClick={() => s.selectRegion(null)}>×</button>
        </span>
      )}
    </div>
  );
}
