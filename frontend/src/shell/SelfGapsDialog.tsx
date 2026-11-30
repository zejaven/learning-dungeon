import { useEffect, useRef, useState } from 'react';
import { fetchSelfGaps, type GenerateBody, type SelfGap } from '@app/engine/api';
import { useAi } from '@app/engine/aiStore';
import { genLanguages } from '@app/engine/genLangStore';
import { useGeneration } from '@app/engine/generationStore';
import { ui, useLang } from '@app/i18n';
import { GenerationView } from './GenerationView';
import { useBackdropClose } from './backdropClose';

interface Draft {
  answer: string;
  approximate: boolean;
  unknown: boolean;
}

interface Props {
  /** The generation store key the run is tracked under. */
  taskKey: string;
  /** What the generation is started with; the gaps step adds its own fields. */
  body: GenerateBody;
  title: string;
  /** Close as soon as the run starts (the caller shows the stream itself). */
  closeOnStart?: boolean;
  /** Called once the run has finished successfully. */
  onDone?: () => void;
  onClose: () => void;
}

/**
 * The step before a `me` topic is written. The backend lists the facts the
 * answer needs and the profile lacks; the candidate answers what they can,
 * marks what they do not know, and the topic is written either way. A field
 * left empty is simply asked again next time.
 *
 * A gap may come with a likely answer the profile gives grounds for. It is a
 * proposal: it is used only when taken over into the field, and then as an
 * approximate fact.
 */
export function SelfGapsDialog({ taskKey, body, title, closeOnStart, onDone, onClose }: Props) {
  const lang = useLang((s) => s.lang);
  const task = useGeneration((s) => s.tasks[taskKey]);
  const start = useGeneration((s) => s.start);
  const [gaps, setGaps] = useState<SelfGap[] | null>(null);
  const [refs, setRefs] = useState<string[]>([]);
  const [drafts, setDrafts] = useState<Draft[]>([]);
  const [error, setError] = useState('');
  const [started, setStarted] = useState(false);
  // One check per dialog: it is two AI runs, and a dev double-mount must not double it.
  const asked = useRef(false);
  const doneSeen = useRef(false);

  // Whether the gaps were actually found. Only then may the run switch the stop rule off: after a
  // failed check nobody has seen what is missing, so `.missing.md` stays the safety net.
  const [checked, setChecked] = useState(false);

  function run(answers: GenerateBody['answers'], profileRefs: string[], proceed: boolean) {
    setStarted(true);
    void start(taskKey, { ...body, proceed, answers, profileRefs });
    if (closeOnStart) onClose();
  }

  // A check of the same question is stored on the server and comes back without an AI run;
  // `stored` says from when, and whether the profile has changed since.
  const [stored, setStored] = useState<{ at: string; stale: boolean } | null>(null);

  function check(refresh: boolean) {
    setError('');
    setGaps(null);
    fetchSelfGaps({
      question: body.question,
      note: body.note,
      provider: useAi.getState().selectedProvider,
      languages: genLanguages(),
      uiLanguage: lang,
      replaceTopicId: body.replaceTopicId,
      refresh,
    })
      .then((res) => {
        setStored(res.checkedAt ? { at: res.checkedAt, stale: res.stale } : null);
        if (!res.readable) {
          setError(ui('selfGapsUnreadable', lang));
          setGaps([]);
          return;
        }
        setRefs(res.refs);
        setChecked(true);
        if (res.gaps.length === 0 && !res.stale) {
          run([], res.refs, true); // nothing to ask
          return;
        }
        // What was typed before a fresh check stays with the questions that came back.
        setDrafts((prev) =>
          res.gaps.map((g) => {
            const i = (gaps ?? []).findIndex((old) => old.question === g.question);
            return i >= 0 && prev[i] ? prev[i] : { answer: '', approximate: false, unknown: false };
          }),
        );
        setGaps(res.gaps);
      })
      .catch((e: Error) => {
        setError(e.message);
        setGaps([]);
      });
  }

  useEffect(() => {
    if (asked.current) return;
    asked.current = true;
    check(false);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (started && task?.status === 'done' && !doneSeen.current) {
      doneSeen.current = true;
      onDone?.();
    }
  }, [started, task?.status, onDone]);

  function patch(i: number, change: Partial<Draft>) {
    setDrafts((all) => all.map((d, j) => (j === i ? { ...d, ...change } : d)));
  }

  function generate() {
    const answers = (gaps ?? []).map((g, i) => ({
      question: g.question,
      answer: drafts[i].unknown ? '' : drafts[i].answer.trim(),
      unknown: drafts[i].unknown,
      approximate: drafts[i].approximate,
    }));
    run(answers, refs, checked);
  }

  const backdrop = useBackdropClose(onClose);
  const checking = gaps === null && !started;
  return (
    <div className="dialog-backdrop" {...backdrop}>
      <div className="dialog" onClick={(e) => e.stopPropagation()}>
        <div className="dialog-head">
          <h2>{title}</h2>
          <button onClick={onClose}>✕</button>
        </div>
        <div className="dialog-body">
          {started ? (
            <GenerationView taskKey={taskKey} />
          ) : checking ? (
            <p className="home-hint self-gaps-checking">{ui('selfGapsChecking', lang)}</p>
          ) : (
            <>
              {error && <div className="output error">{error}</div>}
              {stored && (
                <div className={`self-gaps-stored${stored.stale ? ' stale' : ''}`}>
                  <span>
                    {ui(stored.stale ? 'selfGapsStale' : 'selfGapsStored', lang).replace('{date}', stored.at)}
                  </span>
                  <button type="button" onClick={() => check(true)}>
                    {ui('selfGapsRecheck', lang)}
                  </button>
                </div>
              )}
              {gaps!.length === 0 && stored && !error && <p className="home-hint">{ui('selfGapsNone', lang)}</p>}
              {gaps!.length > 0 && <p className="self-gaps-intro">{ui('selfGapsIntro', lang)}</p>}
              {gaps!.map((g, i) => (
                <div key={i} className="self-gap">
                  <div className="self-gap-question">
                    <span className={`self-gap-badge${g.required ? ' required' : ''}`}>
                      {ui(g.required ? 'selfGapsRequired' : 'selfGapsOptional', lang)}
                    </span>
                    {g.question}
                  </div>
                  {g.why && <div className="self-gap-why">{g.why}</div>}
                  {g.suggestion && (
                    <div className="self-gap-suggestion">
                      <div>
                        <b>{ui('selfGapsSuggestion', lang)}</b> {g.suggestion}
                      </div>
                      <div className="self-gap-why">
                        {ui('selfGapsBasis', lang)} {g.basis}
                      </div>
                      <button
                        type="button"
                        onClick={() => patch(i, { answer: g.suggestion, approximate: true, unknown: false })}
                      >
                        {ui('selfGapsUse', lang)}
                      </button>
                    </div>
                  )}
                  <textarea
                    rows={2}
                    placeholder={ui('selfGapsAnswerPh', lang)}
                    value={drafts[i].answer}
                    disabled={drafts[i].unknown}
                    onChange={(e) => patch(i, { answer: e.target.value })}
                  />
                  <div className="self-gap-flags">
                    <label>
                      <input
                        type="checkbox"
                        checked={drafts[i].approximate}
                        disabled={drafts[i].unknown}
                        onChange={(e) => patch(i, { approximate: e.target.checked })}
                      />
                      {ui('selfGapsApprox', lang)}
                    </label>
                    <label>
                      <input
                        type="checkbox"
                        checked={drafts[i].unknown}
                        onChange={(e) => patch(i, { unknown: e.target.checked })}
                      />
                      {ui('selfGapsUnknown', lang)}
                    </label>
                  </div>
                </div>
              ))}
            </>
          )}
        </div>
        <div className="dialog-foot">
          <button onClick={onClose}>{ui('close', lang)}</button>
          {!started && !checking && (
            <button className="primary" onClick={generate}>
              {ui(gaps!.length > 0 ? 'selfGapsGenerate' : 'selfGapsAnyway', lang)}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
