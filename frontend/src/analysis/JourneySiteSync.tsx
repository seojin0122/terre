import { useEffect, useRef } from 'react';
import { useSearchParams } from 'react-router';
import { useAuth } from '../lib/auth';
import { api, type Site } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { defaultJourneySite, selectedJourneySite } from '../lib/journeySite';
import { LoadError } from '../components/LoadError';
import { useMapView } from './scene';

/** 직접 들어온 진단·액션·보고서도 URL 하나로 패널과 지도의 사업장을 고른다. */
export function JourneySiteSync({ enabled }: { enabled: boolean }) {
  const { me } = useAuth();
  const [params] = useSearchParams();
  const { reload, chooseDefaultSite } = useMapView().sites;
  const actor = `${me?.id}:${me?.role}:${me?.org?.id}`;
  const previousActor = useRef(actor);
  const needsDefault = enabled && me?.role === 'CORP' && !params.has('site');
  // 계정·기업·단계가 바뀌면 이전 응답을 쓰지 않는다. 일반 지도와 명시적 site 주소는 조회하지 않는다.
  const list = useLoad(`journey-default:${actor}:${needsDefault}`, () => needsDefault
    ? api.get<Site[]>('/sites') : Promise.resolve([]), '사업장 목록을 불러오지 못했습니다.');

  // 기존 지도 상태는 CORP 여부만으로 목록을 받는다. 같은 역할의 계정 전환도 새 목록을 기다린다.
  useEffect(() => {
    if (previousActor.current === actor) return;
    previousActor.current = actor;
    reload();
  }, [actor, reload]);

  useEffect(() => {
    if (!needsDefault || !list.data || list.loading || list.error) return;
    const next = defaultJourneySite(params, list.data, me.org?.id);
    if (!next) return;
    const first = selectedJourneySite(next, list.data);
    if (!first) return;
    // 목록을 기다리는 사이 사용자가 명시적으로 고른 사업장이 생겼으면 그 선택을 유지한다.
    chooseDefaultSite(first);
  }, [needsDefault, me, list.data, list.loading, list.error, params, chooseDefaultSite]);

  return needsDefault && list.error ? <div className="panel-b"><LoadError message={list.error}
    retryLabel="사업장 다시 확인" onRetry={list.retry} /></div> : null;
}
