import { buildCatalog, type CatalogEntry } from '@app/catalog';
import { DOMAINS } from '@app/domains';
import type { Vacancy } from '@app/engine/api';
import type { CheatList } from '@app/engine/router';
import type { ManualQuestion, TopicSummary } from '@app/engine/traceTypes';
import type { Localized } from '@app/i18n';
import { entriesInTreeOrder } from '@app/roadmap';
import { companiesOf, companyHas } from '@app/vacancies';

/**
 * Reading speed of a cheat sheet, in words per minute. Slower than prose: it is
 * dense, and the point is to recall each line, not to skim it.
 */
const WORDS_PER_MINUTE = 120;

/** Minutes to read these texts, at least one per text. */
export function readingMinutes(texts: string[]): number {
  return texts.reduce((sum, t) => {
    const words = t.split(/\s+/).filter(Boolean).length;
    return sum + Math.max(1, Math.round(words / WORDS_PER_MINUTE));
  }, 0);
}

/** One topic of a reading run, in the order it is read. */
export interface CheatItem {
  entry: CatalogEntry;
  topicId: string;
  domainId: string;
}

/**
 * The topics of a reading run that have one. An employer's: its topic in the
 * `company` domain first (what to say about them), then its about-me questions,
 * then the rest by domain, each in tree order. All of the employer's vacancies
 * count, current or not: the run was asked for by name.
 */
export function cheatItems(
  list: CheatList,
  topics: TopicSummary[],
  manual: ManualQuestion[],
  vacancies: Vacancy[],
): { title: Localized | string; items: CheatItem[] } {
  const ordered = (domainId: string) =>
    entriesInTreeOrder(buildCatalog(topics, manual, domainId), domainId).flatMap(({ entry, group }) =>
      entry.topicId ? [{ entry, group, topicId: entry.topicId, domainId }] : [],
    );

  if (list.kind === 'group') {
    const rows = ordered(list.domainId).filter((r) => r.group.id === list.groupId);
    return { title: rows[0]?.group.name ?? list.groupId, items: rows };
  }

  const company = companiesOf(vacancies).find((c) => c.key === list.key);
  if (!company) return { title: list.key, items: [] };
  const domains = ['company', 'me', ...DOMAINS.map((d) => d.id).filter((id) => id !== 'company' && id !== 'me')];
  const items: CheatItem[] = [];
  const seen = new Set<string>();
  for (const domainId of domains) {
    for (const row of ordered(domainId)) {
      const own = domainId === 'company' ? row.topicId === company.topicId : companyHas(company, row.entry);
      if (own && !seen.has(row.topicId)) {
        seen.add(row.topicId);
        items.push(row);
      }
    }
  }
  return { title: company.name, items };
}

/** Which topics of a run were marked read, kept per run in this browser only. */
export function loadRead(listKey: string): Set<string> {
  try {
    const raw = localStorage.getItem(`cheatRead:${listKey}`);
    return new Set(raw ? (JSON.parse(raw) as string[]) : []);
  } catch {
    return new Set();
  }
}

export function saveRead(listKey: string, read: Set<string>): void {
  try {
    if (read.size === 0) localStorage.removeItem(`cheatRead:${listKey}`);
    else localStorage.setItem(`cheatRead:${listKey}`, JSON.stringify([...read]));
  } catch {
    /* a convenience only */
  }
}
