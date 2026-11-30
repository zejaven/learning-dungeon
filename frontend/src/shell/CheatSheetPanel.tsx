import { useEffect, useState } from 'react';
import { useAi } from '@app/engine/aiStore';
import { fetchCheatSheet, startCheatSheetGeneration, type CheatSheet } from '@app/engine/api';
import { genLanguages } from '@app/engine/genLangStore';
import { useGeneration } from '@app/engine/generationStore';
import { useStore } from '@app/engine/store';
import type { TopicDetail } from '@app/engine/traceTypes';
import { fmtUi, ui, useLang } from '@app/i18n';
import { langName } from '@app/languages';
import { readingMinutes } from '@app/cheatsheets';
import { AiNoteInput } from '@app/shell/AiNoteInput';
import { GenerationView } from '@app/shell/GenerationView';
import { LanguageSelect } from '@app/shell/LanguageSelect';
import { Markdown } from '@app/shell/Markdown';

/** A private domain's sheet is cut out of its topic, so there is nothing to generate. */
const PRIVATE = new Set(['me', 'company']);

/**
 * The text of a sheet in the UI language, or in another one it has, with the
 * language it is in (null when it is the UI's).
 */
export function sheetText(sheet: CheatSheet, lang: string): { text: string; otherLang: string | null } | null {
  if (sheet.texts[lang]) return { text: sheet.texts[lang], otherLang: null };
  const other = Object.keys(sheet.texts)[0];
  return other ? { text: sheet.texts[other], otherLang: other } : null;
}

/** Where a sheet came from, as a line above it; null for a generated one. */
export function SheetSource({ sheet, stale }: { sheet: CheatSheet; stale: boolean }) {
  const lang = useLang((s) => s.lang);
  if (sheet.source === 'atoms') return <p className="cheat-note">{ui('cheatFromLesson', lang)}</p>;
  if (sheet.source === 'sections') return <p className="cheat-note">{ui('cheatFromSections', lang)}</p>;
  if (stale) return <p className="cheat-note warn">{ui('cheatStale', lang)}</p>;
  return null;
}

/**
 * The cheat sheet of the open topic (`#/q/<id>/cheat`): a two-to-three-minute
 * read before an interview. A topic without a generated sheet shows its lesson's
 * summaries meanwhile and offers the generation; ↻ writes it again (also when
 * the theory changed since).
 */
export function CheatSheetPanel({ topic }: { topic: TopicDetail }) {
  const lang = useLang((s) => s.lang);
  const key = `cheat:${topic.id}`;
  const task = useGeneration((s) => s.tasks[key]);
  const [sheet, setSheet] = useState<CheatSheet | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [note, setNote] = useState('');
  const [regen, setRegen] = useState(false);
  const [startError, setStartError] = useState<string | null>(null);

  // A sheet chained after a topic run was not started from here: pick its task up.
  useEffect(() => {
    void useGeneration.getState().refreshActive();
  }, [topic.id]);

  useEffect(() => {
    let alive = true;
    setError(null);
    fetchCheatSheet(topic.id)
      .then((s) => alive && setSheet(s))
      .catch((e: Error) => alive && setError(e.message));
    return () => {
      alive = false;
    };
  }, [topic.id, task?.status]);

  // The tree's "has a sheet" flag follows a finished run.
  useEffect(() => {
    if (task?.status === 'done') {
      setRegen(false);
      void useStore.getState().loadTopics();
    }
  }, [task?.status]);

  async function generate() {
    setStartError(null);
    try {
      const ref = await startCheatSheetGeneration(
        topic.id,
        useAi.getState().selectedProvider,
        note.trim(),
        genLanguages(),
      );
      useGeneration.getState().attach(ref.taskId, ref.key);
    } catch (e) {
      setStartError((e as Error).message);
    }
  }

  const running = task?.status === 'running';
  const canGenerate = !PRIVATE.has(topic.domainId);
  const shown = sheet ? sheetText(sheet, lang) : null;
  const stale = !!sheet && sheet.stale.includes(shown?.otherLang ?? lang);
  const offerGeneration = canGenerate && !running && (sheet?.source !== 'file' || regen || stale);

  return (
    <div className="cheat-panel">
      <div className="cheat-head">
        {shown && (
          <span className="cheat-time">{fmtUi('cheatReadingTime', lang, readingMinutes([shown.text]))}</span>
        )}
        <div className="spacer" />
        {canGenerate && sheet?.source === 'file' && !running && !stale && (
          <button title={ui('cheatRegenerate', lang)} onClick={() => setRegen((v) => !v)}>
            ↻
          </button>
        )}
      </div>

      {offerGeneration && (
        <div className="home-lesson-gen">
          <LanguageSelect />
          <AiNoteInput value={note} onChange={setNote} />
          <button className="accent" title={ui('cheatGenerateHint', lang)} onClick={() => void generate()}>
            {ui(sheet?.source === 'file' ? 'cheatRegenerate' : 'cheatGenerate', lang)}
          </button>
        </div>
      )}
      {startError && <div className="output error">{startError}</div>}
      {task && (running || task.status === 'error') && <GenerationView taskKey={key} />}

      {error && <div className="output error">{error}</div>}
      {sheet && <SheetSource sheet={sheet} stale={stale} />}
      {sheet && !shown && <p className="home-hint">{ui('cheatNone', lang)}</p>}
      {shown?.otherLang && (
        <p className="cheat-note">{fmtUi('cheatOtherLanguage', lang, langName(shown.otherLang))}</p>
      )}
      {shown && (
        <Markdown className="markdown cheat-markdown">{shown.text}</Markdown>
      )}
    </div>
  );
}
