import { useSyncExternalStore } from 'react';

const QUERY = '(prefers-reduced-motion: reduce)';
const subscribe = (changed: () => void) => {
  const media = window.matchMedia(QUERY);
  media.addEventListener('change', changed);
  return () => media.removeEventListener('change', changed);
};
const snapshot = () => window.matchMedia(QUERY).matches;
export const useReducedMotion = () => useSyncExternalStore(subscribe, snapshot, () => true);
