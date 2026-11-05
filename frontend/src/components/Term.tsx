import { GLOSSARY } from '../copy/glossary';
/** 일반 완성본의 용어 안내. 결과나 판정을 바꾸지 않는다. */
export function Term({ name }: { name: string }) {
  return <span className="term" title={GLOSSARY[name]} aria-label={`${name} 설명: ${GLOSSARY[name]}`}>?</span>;
}
