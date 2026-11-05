import type { ActionPreparation, PreparationRow, PreparationStatus } from './actionPanel';

const STATUS = { met: 'FULFILLED', explained: 'EXPLAINED', unmet: 'OPEN' } as const;
const CLASSES = new Set(['SECURED', 'OBTAINABLE', 'CORP_INPUT']);
const RULES = new Set(['corp', 'map', 'diag', 'site', 'monitor', 'cand']);
const isRecord = (value: unknown): value is Record<string, unknown> => value != null && typeof value === 'object' && !Array.isArray(value);
const optionalText = (value: unknown) => value == null || typeof value === 'string';
const nullableText = (value: unknown) => value == null ? null : value as string;
const invalid = () => { throw new Error('공시 준비 항목 응답을 확인할 수 없습니다. 다시 불러와 주세요.'); };
const statusOf = (value: unknown): PreparationStatus => typeof value === 'string' && Object.hasOwn(STATUS, value)
  ? STATUS[value as keyof typeof STATUS] : invalid();

/** 팀 보고서의 판정·근거 범위를 그대로 쓰고, 준비 안내에 필요한 공개 이름만 변환한다. */
export function toActionPreparation(framework: string, response: unknown): ActionPreparation {
  if (!Array.isArray(response)) return invalid();
  const ids = new Set<number>();
  const indicators: PreparationRow[] = response.map(raw => {
    if (!isRecord(raw) || typeof raw.id !== 'number' || !Number.isSafeInteger(raw.id) || raw.id <= 0 || ids.has(raw.id)
      || typeof raw.name !== 'string' || !raw.name.trim() || typeof raw.rule !== 'string' || !RULES.has(raw.rule)
      || typeof raw.siteScoped !== 'boolean' || typeof raw.evidenceClass !== 'string' || !CLASSES.has(raw.evidenceClass)
      || !Object.hasOwn(raw, 'mvpScope') || !optionalText(raw.mvpScope) || !optionalText(raw.supplyChannel)
      || !optionalText(raw.disclosureCode) || !optionalText(raw.requiredData) || !optionalText(raw.inputType)
      || !Array.isArray(raw.sites)) return invalid();
    ids.add(raw.id);
    const siteIds = new Set<number>();
    const sites = raw.sites.map(site => {
      if (!isRecord(site) || typeof site.siteId !== 'number' || !Number.isSafeInteger(site.siteId) || site.siteId <= 0
        || siteIds.has(site.siteId) || !optionalText(site.siteName)) return invalid();
      siteIds.add(site.siteId);
      return { siteId: site.siteId, siteName: nullableText(site.siteName) ?? '사업장', status: statusOf(site.status) };
    });
    return {
      indicatorId: raw.id, name: raw.name, disclosureCode: nullableText(raw.disclosureCode),
      state: raw.evidenceClass as PreparationRow['state'], rule: raw.rule, hint: null,
      guide: nullableText(raw.requiredData), inputType: nullableText(raw.inputType),
      supplyChannel: nullableText(raw.supplyChannel), mvpScope: nullableText(raw.mvpScope), status: statusOf(raw.status),
      // map·diag·site는 기업 입력 범위와 관계없이 사업장마다 근거를 모으는 서버 규칙이다.
      siteScoped: raw.siteScoped || ['map', 'diag', 'site'].includes(raw.rule), sites,
    };
  });
  return { framework, indicators };
}
