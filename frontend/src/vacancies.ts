import type { CatalogEntry } from '@app/catalog';
import type { Vacancy, VacancyItem } from '@app/engine/api';

/** One employer of the company filter: its vacancies, current or not, under one key. */
export interface Company {
  key: string;
  /** The name of its first vacancy, as the Job Search App spells it. */
  name: string;
  /** At least one of its vacancies is still current. */
  active: boolean;
  vacancies: Vacancy[];
  /** Its topic in the `company` domain, when there is one. */
  topicId: string | null;
}

/** A question's link to one vacancy, with why the picker chose it there. */
export interface VacancyLink {
  vacancy: Vacancy;
  item: VacancyItem;
}

/**
 * Whether a vacancy item points at this entry. The picker names a topic or a
 * question (`manual-N`); a question that has got its topic since is the same
 * entry, so both ids count.
 */
function points(item: VacancyItem, entry: CatalogEntry): boolean {
  return item.ref === entry.id || (!!entry.topicId && item.ref === entry.topicId);
}

/** The vacancies taken into account: all of them, or only the current ones. */
export function shownVacancies(vacancies: Vacancy[], showInactive: boolean): Vacancy[] {
  return showInactive ? vacancies : vacancies.filter((v) => v.active);
}

/** The companies of these vacancies, current ones first, each by name. */
export function companiesOf(vacancies: Vacancy[]): Company[] {
  const byKey = new Map<string, Company>();
  for (const v of vacancies) {
    const key = v.companyKey || v.company.toLowerCase();
    const known = byKey.get(key);
    if (known) {
      known.vacancies.push(v);
      known.active ||= v.active;
      known.topicId ??= v.companyTopicId;
    } else {
      byKey.set(key, { key, name: v.company, active: v.active, vacancies: [v], topicId: v.companyTopicId });
    }
  }
  return [...byKey.values()].sort(
    (a, b) => Number(b.active) - Number(a.active) || a.name.localeCompare(b.name),
  );
}

/** Every link of an entry among these vacancies. */
export function linksOf(entry: CatalogEntry, vacancies: Vacancy[]): VacancyLink[] {
  const links: VacancyLink[] = [];
  for (const vacancy of vacancies) {
    const item = vacancy.items.find((i) => points(i, entry));
    if (item) links.push({ vacancy, item });
  }
  return links;
}

/** Whether a company's vacancies picked this entry. */
export function companyHas(company: Company, entry: CatalogEntry): boolean {
  return company.vacancies.some((v) => v.items.some((i) => points(i, entry)));
}

/** Picked only for vacancies that are no longer current: shown grey. */
export function isStale(links: VacancyLink[]): boolean {
  return links.length > 0 && links.every((l) => !l.vacancy.active);
}

/**
 * The generation note an about-me question starts with: the notes its vacancies
 * sent (the filtered company's alone when one is picked, current ones before the
 * rest), or the question's own note from before the vacancies carried them.
 */
export function vacancyNote(links: VacancyLink[], companyKey: string | null, fallback?: string): string {
  const own = companyKey ? links.filter((l) => l.vacancy.companyKey === companyKey) : links;
  const notes = [...own]
    .sort((a, b) => Number(b.vacancy.active) - Number(a.vacancy.active))
    .map((l) => l.item.note?.trim())
    .filter((n): n is string => !!n);
  return notes.length > 0 ? [...new Set(notes)].join('\n\n---\n\n') : (fallback ?? '');
}
