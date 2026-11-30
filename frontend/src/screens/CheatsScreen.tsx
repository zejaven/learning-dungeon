import { useEffect, useMemo, useState } from 'react';
import { cheatItems, loadRead, readingMinutes, saveRead } from '@app/cheatsheets';
import { fetchCheatSheet, type CheatSheet } from '@app/engine/api';
import { navigate, routeForCheatList, routeForQuestion, type CheatList } from '@app/engine/router';
import { useStore } from '@app/engine/store';
import { useVacancies } from '@app/engine/vacancyStore';
import { fmtUi, tl, ui, useLang } from '@app/i18n';
import { langName } from '@app/languages';
import { SheetSource, sheetText } from '@app/shell/CheatSheetPanel';
import { LangSwitcher } from '@app/shell/LangSwitcher';
import { Markdown } from '@app/shell/Markdown';
import { OfflineBadge } from '@app/shell/OfflineBadge';
import { SettingsButton } from '@app/shell/SettingsButton';
import { ThemeSwitcher } from '@app/shell/ThemeSwitcher';

/**
 * Going over a set of topics before an interview (`#/cheats/...`): the cheat
 * sheets of one employer's picked questions, or of one module or category, on
 * one page in reading order, with how long it takes and what was read. "Read"
 * is kept per run in this browser, so the page can be left and picked up again.
 */
export function CheatsScreen({ list }: { list: CheatList }) {
  const lang = useLang((s) => s.lang);
  const topics = useStore((s) => s.topics);
  const manual = useStore((s) => s.manualQuestions);
  const vacancies = useVacancies((s) => s.vacancies);
  const { title, items } = useMemo(
    () => cheatItems(list, topics, manual, vacancies),
    [list, topics, manual, vacancies],
  );
  const listKey = routeForCheatList(list);
  const [read, setRead] = useState<Set<string>>(() => loadRead(listKey));
  const [sheets, setSheets] = useState<Record<string, CheatSheet | 'error'>>({});

  useEffect(() => setRead(loadRead(listKey)), [listKey]);

  const ids = items.map((i) => i.topicId).join(',');
  useEffect(() => {
    let alive = true;
    for (const id of ids ? ids.split(',') : []) {
      fetchCheatSheet(id)
        .then((s) => alive && setSheets((m) => ({ ...m, [id]: s })))
        .catch(() => alive && setSheets((m) => ({ ...m, [id]: 'error' })));
    }
    return () => {
      alive = false;
    };
  }, [ids]);

  function toggleRead(id: string) {
    const next = new Set(read);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    setRead(next);
    saveRead(listKey, next);
  }

  function clearRead() {
    setRead(new Set());
    saveRead(listKey, new Set());
  }

  const texts = items.flatMap((i) => {
    const s = sheets[i.topicId];
    const shown = s && s !== 'error' ? sheetText(s, lang) : null;
    return shown ? [shown.text] : [];
  });
  const left = items.filter((i) => !read.has(i.topicId)).flatMap((i) => {
    const s = sheets[i.topicId];
    const shown = s && s !== 'error' ? sheetText(s, lang) : null;
    return shown ? [shown.text] : [];
  });
  const readCount = items.filter((i) => read.has(i.topicId)).length;
  const topicTitle = (id: string, fallback: string) => {
    const t = topics.find((x) => x.id === id);
    return t ? tl(t.title, lang) : fallback;
  };

  return (
    <div className="app">
      <header className="header">
        <button onClick={() => window.history.length > 1 ? window.history.back() : navigate('/')}>
          {ui('backHome', lang)}
        </button>
        <h1>
          ⚡ {tl(title, lang)}
        </h1>
        <SettingsButton />
        <OfflineBadge />
        <div className="spacer" />
        <ThemeSwitcher />
        <LangSwitcher />
      </header>

      <div className="cheats-main">
        <div className="cheats-summary">
          <span>
            {fmtUi('cheatRunSummary', lang, items.length, readingMinutes(texts))}
          </span>
          {items.length > 0 && (
            <span>
              {fmtUi('cheatRunRead', lang, readCount, items.length)}
              {readCount > 0 && readCount < items.length && ` · ${fmtUi('cheatRunLeft', lang, readingMinutes(left))}`}
            </span>
          )}
          {readCount > 0 && (
            <button className="link-btn" onClick={clearRead}>
              {ui('cheatRunReset', lang)}
            </button>
          )}
        </div>

        {items.length === 0 && <p className="home-hint">{ui('cheatRunEmpty', lang)}</p>}

        {items.length > 0 && (
          <ol className="cheats-toc">
            {items.map((i) => (
              <li key={i.topicId} className={read.has(i.topicId) ? 'read' : undefined}>
                <button
                  className="link-btn"
                  onClick={() =>
                    document.getElementById(`cheat-${i.topicId}`)?.scrollIntoView({ behavior: 'smooth' })
                  }
                >
                  {read.has(i.topicId) ? '✓ ' : ''}
                  {topicTitle(i.topicId, tl(i.entry.question, lang))}
                </button>
              </li>
            ))}
          </ol>
        )}

        {items.map((i, n) => {
          const s = sheets[i.topicId];
          const shown = s && s !== 'error' ? sheetText(s, lang) : null;
          const isRead = read.has(i.topicId);
          return (
            <section key={i.topicId} id={`cheat-${i.topicId}`} className={`cheat-card${isRead ? ' read' : ''}`}>
              <div className="cheat-card-head">
                <h2>
                  {n + 1}. {topicTitle(i.topicId, tl(i.entry.question, lang))}
                </h2>
                <button className="link-btn" onClick={() => navigate(routeForQuestion(i.entry.id))}>
                  {ui('cheatOpenTopic', lang)}
                </button>
              </div>
              {s === undefined && <p className="home-hint">…</p>}
              {s === 'error' && <div className="output error">{ui('cheatLoadFailed', lang)}</div>}
              {s && s !== 'error' && (
                <SheetSource sheet={s} stale={s.stale.includes(shown?.otherLang ?? lang)} />
              )}
              {s && s !== 'error' && !shown && <p className="home-hint">{ui('cheatNone', lang)}</p>}
              {shown?.otherLang && (
                <p className="cheat-note">{fmtUi('cheatOtherLanguage', lang, langName(shown.otherLang))}</p>
              )}
              {shown && <Markdown className="markdown cheat-markdown">{shown.text}</Markdown>}
              <button className={isRead ? undefined : 'primary'} onClick={() => toggleRead(i.topicId)}>
                {ui(isRead ? 'cheatMarkUnread' : 'cheatMarkRead', lang)}
              </button>
            </section>
          );
        })}
      </div>
    </div>
  );
}
