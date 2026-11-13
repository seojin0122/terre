import { api } from './api';

export type SpeciesRole = 'CORP' | 'CONSULTANT' | 'ADMIN';
export interface SpeciesFieldOption { key: string; label: string }
export interface ServiceSettingsUpdate {
  paywallEnabled: boolean;
  freeIssueGroups: string[];
  freeIssueLimit: number;
  speciesFieldsByRole: Record<SpeciesRole, string[]>;
}
export interface ServiceSettingsView extends ServiceSettingsUpdate {
  availableSpeciesFields: SpeciesFieldOption[];
  /** INVALID: 저장된 값 일부가 잘못되어 서버가 안전한 대체값을 보냈다(DB 값은 그대로) */
  status?: 'AVAILABLE' | 'INVALID';
}

export const serviceSettingsApi = {
  get: () => api.get<ServiceSettingsView>('/admin/service-settings'),
  save: (body: ServiceSettingsUpdate) => api.put<ServiceSettingsView>('/admin/service-settings', body),
};
