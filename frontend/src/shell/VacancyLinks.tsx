import type { CatalogEntry } from '@app/catalog';
import { useVacancies } from '@app/engine/vacancyStore';
import { ui, useLang } from '@app/i18n';
import { linksOf, shownVacancies } from '@app/vacancies';

/**
 * Which vacancies the Job Search App picked a question for, and the picker's reason
 * for each — so the vacancy card there need not be opened to see it. Folded to one
 * line of companies; nothing when no vacancy picked it.
 */
export function VacancyLinks({ entry }: { entry: CatalogEntry }) {
  const lang = useLang((s) => s.lang);
  const vacancies = useVacancies((s) => s.vacancies);
  const showInactive = useVacancies((s) => s.showInactive);
  const links = linksOf(entry, shownVacancies(vacancies, showInactive)).sort(
    (a, b) => Number(b.vacancy.active) - Number(a.vacancy.active),
  );
  if (links.length === 0) return null;
  const companies = [...new Set(links.map((l) => l.vacancy.company))].join(', ');
  return (
    <details className="vacancy-links">
      <summary>
        🏢 {ui('vacancyLinksTitle', lang)}: {companies}
      </summary>
      <ul>
        {links.map(({ vacancy, item }) => (
          <li key={vacancy.id} className={vacancy.active ? undefined : 'stale'}>
            <strong>{vacancy.company}</strong>
            {vacancy.title && <> — {vacancy.title}</>}
            {!vacancy.active && <> ({ui('vacancyNotCurrent', lang)})</>}
            {item.reason && <div className="vacancy-reason">{item.reason}</div>}
          </li>
        ))}
      </ul>
    </details>
  );
}
