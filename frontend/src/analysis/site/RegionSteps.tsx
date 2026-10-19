// 지역을 차례로 고르기: 시도 → 시군구 → 읍면동. 이름 검색과 같이 쓰며, 고를 때마다 onPick 으로 알려 지도를 그 지역에 맞춘다.
// 목록은 행정경계 자료의 이름이다(리 단위 경계와 주소 검색은 쓰지 않는다, 기능명세 6행).

import { useEffect, useRef, useState } from 'react';
import { api, type RegionHit } from '../../lib/api';

/** 한 단계 아래 지역 목록. 못 받으면 빈 목록(그 단계를 고를 수 없게 된다) */
const list = (parent?: string) =>
  api.get<RegionHit[]>(`/regions/list${parent ? `?parent=${encodeURIComponent(parent)}` : ''}`).catch(() => [] as RegionHit[]);

export function RegionSteps({ onPick }: { onPick: (r: RegionHit) => void }) {
  const [sido, setSido] = useState<RegionHit[]>([]);
  const [sgg, setSgg] = useState<RegionHit[]>([]);
  const [emd, setEmd] = useState<RegionHit[]>([]);
  const [pick, setPick] = useState({ sido: '', sgg: '', emd: '' });
  // 고를 때마다 번호를 올려, 늦게 도착한 이전 선택의 아래 목록은 버린다(서울 → 부산을 빨리 바꿔도 부산 아래에 서울 구가 끼지 않게)
  const seq = useRef(0);

  useEffect(() => {
    let live = true;
    list().then(rows => live && setSido(rows));
    return () => {
      live = false;
    };
  }, []);

  const chooseSido = async (code: string) => {
    const n = ++seq.current;
    setPick({ sido: code, sgg: '', emd: '' });
    setSgg([]);
    setEmd([]);
    const h = sido.find(x => x.code === code);
    if (!h) return;
    onPick(h);
    const rows = await list(code);
    if (n === seq.current) setSgg(rows);
  };
  const chooseSgg = async (code: string) => {
    const n = ++seq.current;
    setPick(p => ({ ...p, sgg: code, emd: '' }));
    setEmd([]);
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
    <div className="region-steps" role="group" aria-label="지역 차례로 고르기">
      <select className="inp" aria-label="시도" value={pick.sido} onChange={e => chooseSido(e.target.value)}>
        <option value="">시도</option>
        {sido.map(x => <option key={x.code} value={x.code}>{x.name}</option>)}
      </select>
      <select className="inp" aria-label="시군구" value={pick.sgg} disabled={!sgg.length} onChange={e => chooseSgg(e.target.value)}>
        <option value="">시군구</option>
        {sgg.map(x => <option key={x.code} value={x.code}>{x.name}</option>)}
      </select>
      <select className="inp" aria-label="읍면동" value={pick.emd} disabled={!emd.length} onChange={e => chooseEmd(e.target.value)}>
        <option value="">읍면동</option>
        {emd.map(x => <option key={x.code} value={x.code}>{x.name}</option>)}
      </select>
    </div>
  );
}
