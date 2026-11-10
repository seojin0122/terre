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
}

export const serviceSettingsApi = {
  get: () => api.get<ServiceSettingsView>('/admin/service-settings'),
  save: (body: ServiceSettingsUpdate) => api.put<ServiceSettingsView>('/admin/service-settings', body),
};
