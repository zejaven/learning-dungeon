import { create } from 'zustand';
import { fetchVacancies, type Vacancy } from '@app/engine/api';

/**
 * The vacancies the Job Search App synced, and the tree's company filter over them.
 * The filter (a company key) and "show the ones no longer current" persist like the
 * domain; a company that is not shown (no questions in the open domain, or no longer
 * current while those are hidden) simply leaves the tree unfiltered.
 */
interface VacancyState {
  vacancies: Vacancy[];
  companyKey: string | null;
  showInactive: boolean;
  load: () => Promise<void>;
  setCompany: (key: string | null) => void;
  setShowInactive: (show: boolean) => void;
}

function read(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function write(key: string, value: string | null) {
  try {
    if (value === null) localStorage.removeItem(key);
    else localStorage.setItem(key, value);
  } catch {
    /* ignore */
  }
}

export const useVacancies = create<VacancyState>((set) => ({
  vacancies: [],
  companyKey: read('companyFilter'),
  showInactive: read('companyFilterInactive') === '1',
  async load() {
    set({ vacancies: await fetchVacancies() });
  },
  setCompany: (companyKey) => {
    write('companyFilter', companyKey);
    set({ companyKey });
  },
  setShowInactive: (showInactive) => {
    write('companyFilterInactive', showInactive ? '1' : null);
    set({ showInactive });
  },
}));
