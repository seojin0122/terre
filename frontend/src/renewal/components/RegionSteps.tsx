// 지역을 차례로 고르기: 시도 → 시군구 → 읍면동(행정동). 이름 검색과 같이 쓰며, 고를 때마다 지도를 그 지역으로 맞춘다.
// 목록은 행정경계 자료의 이름이다(리 단위 경계와 주소 검색은 쓰지 않는다, 기능명세 6행).

import { useEffect, useRef, useState } from 'react';
import { api, type RegionHit } from '../lib/api';

const list = (parent?: string) => api.get<RegionHit[]>(`/regions/list${parent ? `?parent=${parent}` : ''}`).catch(() => [] as RegionHit[]);

/**
 * initial: 이름 검색으로 고른 지역. 주면 세 칸을 그 지역까지 채워 둔다(검색 결과와 단계 선택이 따로 놀지 않게).
 * 행정구역 코드는 앞자리가 상위 지역 코드다(시도 2자리 · 시군구 5자리 · 읍면동 10자리).
 */
export function RegionSteps({ onPick, initial }: { onPick: (r: RegionHit) => void; initial?: RegionHit | null }) {
  const [sido, setSido] = useState<RegionHit[]>([]);
  const [sgg, setSgg] = useState<RegionHit[]>([]);
  const [emd, setEmd] = useState<RegionHit[]>([]);
  const [pick, setPick] = useState({ sido: '', sgg: '', emd: '' });
  // 고를 때마다 번호를 올려, 늦게 도착한 이전 선택의 하위 목록은 버린다(서울 → 부산을 빨리 바꿔도 부산 아래에 서울 구가 끼지 않게)
  const seq = useRef(0);
  // 처음 받은 지역만 쓴다. 이 칸에서 고른 지역이 다시 initial 로 들어와도 목록을 다시 채우지 않는다
  const first = useRef(initial ?? null);
  useEffect(() => {
    let live = true;
    const n = seq.current;
    (async () => {
      const top = await list();
      if (!live) return;
      setSido(top);
      const r = first.current;
      if (!r) return;
      const sidoCode = r.code.slice(0, 2);
      const sggCode = r.level === 'SIDO' ? '' : r.code.slice(0, 5);
      const [sggRows, emdRows] = await Promise.all([list(sidoCode), sggCode ? list(sggCode) : Promise.resolve([] as RegionHit[])]);
      // 그사이 사용자가 직접 고르기 시작했으면 덮어쓰지 않는다
      if (!live || n !== seq.current) return;
      setSgg(sggRows); setEmd(emdRows);
      setPick({ sido: sidoCode, sgg: sggCode, emd: r.level === 'EMD' ? r.code : '' });
    })();
    return () => { live = false; };
  }, []);

  const chooseSido = async (code: string) => {
    const n = ++seq.current;
    setPick({ sido: code, sgg: '', emd: '' }); setSgg([]); setEmd([]);
    const h = sido.find(x => x.code === code);
    if (!h) return;
    onPick(h);
    const rows = await list(code);
    if (n === seq.current) setSgg(rows);
  };
  const chooseSgg = async (code: string) => {
    const n = ++seq.current;
    setPick(p => ({ ...p, sgg: code, emd: '' })); setEmd([]);
    const h = sgg.find(x => x.code === code);
    if (!h) return;
    onPick(h);
    const rows = await list(code);
    if (n === seq.current) setEmd(rows);
  };
  const chooseEmd = (code: string) => {
    setPick(p => ({ ...p, emd: code }));
    const h = emd.find(x => x.code === code);
    if (h) onPick(h);
  };

  return (
    <div className="region-steps" role="group" aria-label="행정구역 단계별 선택">
      <select className="sel" aria-label="시도" value={pick.sido} onChange={e => chooseSido(e.target.value)}>
        <option value="">시도</option>{sido.map(x => <option key={x.code} value={x.code}>{x.name}</option>)}
      </select>
      <select className="sel" aria-label="시군구" value={pick.sgg} disabled={!sgg.length} onChange={e => chooseSgg(e.target.value)}>
        <option value="">시군구</option>{sgg.map(x => <option key={x.code} value={x.code}>{x.name}</option>)}
      </select>
      <select className="sel" aria-label="읍면동" value={pick.emd} disabled={!emd.length} onChange={e => chooseEmd(e.target.value)}>
        <option value="">읍면동</option>{emd.map(x => <option key={x.code} value={x.code}>{x.name}</option>)}
      </select>
    </div>
  );
}
