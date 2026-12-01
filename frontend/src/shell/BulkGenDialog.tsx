import { useEffect, useRef, useState } from 'react';
import type { BulkKind } from '@app/engine/api';
import { useBulk } from '@app/engine/bulkStore';
import { ui, useLang } from '@app/i18n';
import { useBackdropClose } from './backdropClose';

const BULK_TITLE: Record<BulkKind, string> = {
  theory: 'bulkDialogTitleTheory',
  atoms: 'bulkDialogTitleAtoms',
  tasks: 'bulkDialogTitleTasks',
  cheats: 'bulkDialogTitleCheats',
};

/** One item the run could generate: where it sits in the tree, and which employers picked it. */
export interface BulkRow {
  /** Its module (or, without a roadmap, its category). */
  groupId: string;
  /** Already localized. */
  groupName: string;
  /** Keys of the companies whose vacancies picked it. */
  companies: string[];
}

/** An employer of the company filter that picked at least one of the rows. */
export interface BulkCompany {
  key: string;
  name: string;
  /** At least one of its vacancies is still current. */
  active: boolean;
}

interface Group {
  id: string;
  name: string;
  count: number;
}

/** "HH:mm" a given number of hours from now (default stop time suggestion). */
function defaultEndTime(hoursAhead: number): string {
  const t = new Date(Date.now() + hoursAhead * 3_600_000);
  return `${String(t.getHours()).padStart(2, '0')}:${String(t.getMinutes()).padStart(2, '0')}`;
}

function toggled(set: Set<string>, id: string): Set<string> {
  const next = new Set(set);
  if (next.has(id)) next.delete(id);
  else next.add(id);
  return next;
}

/**
 * Start-confirmation dialog for a bulk-generation run: which modules to cover
 * (all by default) and, optionally, only what some employers' vacancies picked
 * (none ticked = no such limit; the tree's company filter starts ticked), and so
 * how many items will be generated; the stop time (time-of-day; already past
 * today = tomorrow) and the usage cap that must hold once the 5-hour limit
 * window outlives the stop time.
 */
export function BulkGenDialog({
  kind,
  rows,
  companies,
  initialCompany,
  groupsAreModules,
  onConfirm,
  onClose,
}: {
  kind: BulkKind;
  rows: BulkRow[];
  companies: BulkCompany[];
  /** The company the tree is filtered by, ticked at the start. */
  initialCompany: string | null;
  /** True where the tree is a roadmap of modules; otherwise the groups are categories. */
  groupsAreModules: boolean;
  /** `rows` indices to generate, in their order. */
  onConfirm: (rowIndices: number[], endTime: string, maxPercent: number, maxWeeklyPercent: number) => void;
  onClose: () => void;
}) {
  const lang = useLang((s) => s.lang);
  const [pickedCompanies, setPickedCompanies] = useState<Set<string>>(
    () => new Set(initialCompany && companies.some((c) => c.key === initialCompany) ? [initialCompany] : []),
  );
  const byCompany = (r: BulkRow) => pickedCompanies.size === 0 || r.companies.some((k) => pickedCompanies.has(k));

  // Every module stays listed, with what the company choice leaves in it.
  const groups: Group[] = [];
  for (const r of rows) {
    let g = groups.find((x) => x.id === r.groupId);
    if (!g) groups.push((g = { id: r.groupId, name: r.groupName, count: 0 }));
    if (byCompany(r)) g.count++;
  }
  const companyCount = (key: string) => rows.filter((r) => r.companies.includes(key)).length;

  const [picked, setPicked] = useState<Set<string>>(() => new Set(rows.map((r) => r.groupId)));
  const allRef = useRef<HTMLInputElement>(null);
  const allPicked = groups.every((g) => picked.has(g.id));
  const nonePicked = groups.every((g) => !picked.has(g.id));
  const chosen = rows.flatMap((r, i) => (picked.has(r.groupId) && byCompany(r) ? [i] : []));
  const count = chosen.length;
  // "All" shows a dash when only some are picked; that state exists only as a DOM property.
  useEffect(() => {
    if (allRef.current) allRef.current.indeterminate = !allPicked && !nonePicked;
  }, [allPicked, nonePicked]);

  function toggle(id: string) {
    setPicked((prev) => toggled(prev, id));
  }

  const starting = useBulk((s) => s.starting);
  const error = useBulk((s) => s.error);
  const [endTime, setEndTime] = useState(() => defaultEndTime(6));
  const [maxPercent, setMaxPercent] = useState(80);
  // Half a 5-hour window and half a week's quota are very different decisions,
  // so each limit gets its own cap.
  const [maxWeeklyPercent, setMaxWeeklyPercent] = useState(90);
  // Continuous mode: no deadline, the caps simply hold in every window.
  const [noDeadline, setNoDeadline] = useState(false);

  const canConfirm = !starting && count > 0 && (noDeadline || /^\d{2}:\d{2}$/.test(endTime));

  const backdrop = useBackdropClose(onClose);
  return (
    <div className="dialog-backdrop" {...backdrop}>
      <div className="dialog" onClick={(e) => e.stopPropagation()}>
        <div className="dialog-head">
          <h2>{ui(BULK_TITLE[kind], lang)}</h2>
          <button onClick={onClose}>✕</button>
        </div>
        <div className="dialog-body">
          <div className="bulk-groups-head">
            <span>{ui(groupsAreModules ? 'bulkModules' : 'bulkCategories', lang)}</span>
            <label>
              <input
                ref={allRef}
                type="checkbox"
                checked={allPicked}
                onChange={() => setPicked(allPicked ? new Set() : new Set(groups.map((g) => g.id)))}
              />
              {ui('bulkAllGroups', lang)}
            </label>
          </div>
          <div className="bulk-groups">
            {groups.map((g) => (
              <label key={g.id} className={g.count === 0 ? 'empty' : undefined}>
                <input type="checkbox" checked={picked.has(g.id)} onChange={() => toggle(g.id)} />
                <span className="bulk-group-name">{g.name}</span>
                <span className="bulk-group-count">{g.count}</span>
              </label>
            ))}
          </div>
          {companies.length > 0 && (
            <>
              <div className="bulk-groups-head bulk-companies-head">
                <span>{ui('bulkCompanies', lang)}</span>
                {pickedCompanies.size > 0 && (
                  <button type="button" className="link-btn" onClick={() => setPickedCompanies(new Set())}>
                    {ui('bulkCompaniesClear', lang)}
                  </button>
                )}
              </div>
              <div className="bulk-groups">
                {companies.map((c) => (
                  <label key={c.key} className={c.active ? undefined : 'empty'}>
                    <input
                      type="checkbox"
                      checked={pickedCompanies.has(c.key)}
                      onChange={() => setPickedCompanies((prev) => toggled(prev, c.key))}
                    />
                    <span className="bulk-group-name">
                      {c.name}
                      {c.active ? '' : ` (${ui('vacancyNotCurrent', lang)})`}
                    </span>
                    <span className="bulk-group-count">{companyCount(c.key)}</span>
                  </label>
                ))}
              </div>
              <p className="bulk-companies-hint">
                {ui(pickedCompanies.size > 0 ? 'bulkCompaniesOn' : 'bulkCompaniesOff', lang)}
              </p>
            </>
          )}
          <p>
            {ui('bulkDialogCount', lang)} <strong>{count}</strong>
          </p>

          <label style={{ display: 'flex', gap: 8, alignItems: 'flex-start', cursor: 'pointer' }}>
            <input
              type="checkbox"
              checked={noDeadline}
              onChange={(e) => setNoDeadline(e.target.checked)}
            />
            <span>{ui('bulkNoDeadline', lang)}</span>
          </label>

          {noDeadline ? (
            <p style={{ color: 'var(--muted)', fontSize: 12, margin: '4px 0 0' }}>
              {ui('bulkNoDeadlineHint', lang)}
            </p>
          ) : (
            <>
              <label style={{ display: 'block', fontSize: 13, margin: '12px 0 4px' }}>
                {ui('bulkEndTime', lang)}
              </label>
              <input type="time" value={endTime} onChange={(e) => setEndTime(e.target.value)} />
              <p style={{ color: 'var(--muted)', fontSize: 12, marginTop: 4 }}>
                {ui('bulkEndTimeHint', lang)}
              </p>
            </>
          )}

          <label style={{ display: 'block', fontSize: 13, margin: '12px 0 4px' }}>
            {ui(noDeadline ? 'bulkMaxPercentWindow' : 'bulkMaxPercent', lang)}
          </label>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <input
              type="range"
              min={0}
              max={100}
              step={5}
              value={maxPercent}
              onChange={(e) => setMaxPercent(Number(e.target.value))}
              style={{ flex: 1 }}
            />
            <span className="bulk-slider-value">{maxPercent}%</span>
          </div>
          <p style={{ color: 'var(--muted)', fontSize: 12, marginTop: 4 }}>
            {ui(noDeadline ? 'bulkMaxPercentWindowHint' : 'bulkMaxPercentHint', lang)}
          </p>

          <label style={{ display: 'block', fontSize: 13, margin: '12px 0 4px' }}>
            {ui('bulkMaxWeeklyPercent', lang)}
          </label>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <input
              type="range"
              min={0}
              max={100}
              step={5}
              value={maxWeeklyPercent}
              onChange={(e) => setMaxWeeklyPercent(Number(e.target.value))}
              style={{ flex: 1 }}
            />
            <span className="bulk-slider-value">{maxWeeklyPercent}%</span>
          </div>
          <p style={{ color: 'var(--muted)', fontSize: 12, marginTop: 4 }}>
            {ui('bulkMaxWeeklyPercentHint', lang)}
          </p>

          {error && (
            <p style={{ color: 'var(--bad)', fontSize: 13, marginTop: 8 }}>{error}</p>
          )}
        </div>
        <div className="dialog-foot">
          <button onClick={onClose}>{ui('close', lang)}</button>
          <button
            className="primary"
            disabled={!canConfirm}
            onClick={() => onConfirm(chosen, noDeadline ? '' : endTime, maxPercent, maxWeeklyPercent)}
          >
            {ui('bulkStart', lang)}
          </button>
        </div>
      </div>
    </div>
  );
}
