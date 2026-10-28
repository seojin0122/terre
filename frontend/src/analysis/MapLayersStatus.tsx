import { LoadError } from '../components/LoadError';
import { MAP_LAYER_TEXT as T } from '../copy/map';

interface Props {
  loading: boolean;
  error: string | undefined;
  empty: boolean;
  onRetry: () => void;
}

/** 조회 실패를 보호지역이 없는 정상 응답과 구분한다. 지도 전체의 조작은 계속할 수 있다. */
export function MapLayersStatus({ loading, error, empty, onRetry }: Props) {
  if (loading) return <p className="note" role="status">{T.loading}</p>;
  if (error !== undefined) return <LoadError message={T.failed} retryLabel={T.retry} onRetry={onRetry} />;
  return empty ? <p className="note">{T.empty}</p> : null;
}
