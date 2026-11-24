import { useEffect, useRef, useState } from 'react';
import { saveBossAnswer, streamSse, type SpeechTiming } from '@app/engine/api';
import { domainById, domainOf } from '@app/domains';
import { useAi } from '@app/engine/aiStore';
import { parseTextDelta } from '@app/engine/aiStream';
import { useOffline } from '@app/engine/offlineStore';
import { useStore } from '@app/engine/store';
import type { BossQuestion } from '@app/engine/traceTypes';
import { langsOf, tlStrict, ui, useLang, type Lang } from '@app/i18n';
import { MissingLanguage } from '@app/shell/MissingLanguage';
import { Markdown } from './Markdown';
import { VoiceInputButton } from './VoiceInputButton';
import { useDictationInsert } from './dictation';

export const PASS_SCORE = 6;

/**
 * In a spoken domain, the highest score of an answer with no recording behind
 * it; below the pass mark on purpose. The backend tells the grader the same
 * (`SpokenAnswerGrading.WRITTEN_SCORE_CAP`); this is what enforces it.
 */
export const WRITTEN_SCORE_CAP = 5;

/** A recorded answer may be corrected (names Whisper misheard), not rewritten. */
const MAX_EDIT_GROWTH = 1.25;
const LONG_PAUSE_SECONDS = 3;

function countWords(text: string): number {
  const t = text.trim();
  return t ? t.split(/\s+/).length : 0;
}

function clock(seconds: number): string {
  const s = Math.round(seconds);
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}

/** Extracts the `SCORE: <n>/10` integer the examiner is told to emit first. */
export function parseScore(text: string): number | null {
  const m = text.match(/SCORE:\s*(\d+)\s*\/\s*10/i);
  if (!m) return null;
  const n = parseInt(m[1], 10);
  return Number.isFinite(n) ? Math.max(0, Math.min(10, n)) : null;
}

/** Hides the machine-readable score line so only the prose verdict shows. */
export function stripScoreLine(text: string): string {
  const stripped = text.replace(/^\s*SCORE:\s*\d+\s*\/\s*10[ \t]*\r?\n?/i, '');
  return stripped === text ? text : stripped.replace(/^\s+/, '');
}

export function ScoreBadge({ score, lang }: { score: number | null; lang: Lang }) {
  const tone = score == null ? 'none' : score >= PASS_SCORE ? 'pass' : 'fail';
  return (
    <span className={`boss-score ${tone}`}>
      {ui('score', lang)}: {score == null ? ui('notScored', lang) : `${score}/10`}
    </span>
  );
}

interface BossQuestionFormProps {
  topicId: string;
  question: BossQuestion;
  /** Fired after a passing answer has been persisted. */
  onPassed?: () => void;
  /** Lets the host disable its own chrome while an evaluation streams. */
  onBusyChange?: (busy: boolean) => void;
}

/**
 * One boss-fight question: free-text answer, AI-graded over SSE
 * (`/api/assistant/evaluate`, first line `SCORE: <n>/10`), persisted via
 * `saveBossAnswer`. Shared by the Boss Fight dialog and the lesson's inline
 * boss units so grading/persistence exist exactly once.
 */
export function BossQuestionForm({ topicId, question, onPassed, onBusyChange }: BossQuestionFormProps) {
  const results = useStore((s) => s.bossFightResults);
  const setResult = useStore((s) => s.setBossFightResult);
  const markTopicCompleted = useStore((s) => s.markTopicCompleted);
  const celebrateTopic = useStore((s) => s.celebrateTopic);
  const alreadyCompleted = useStore((s) => s.topicCompleted);
  // A topic that has a lesson celebrates when the LESSON is finished (its boss
  // units are that lesson's last step, and the recompute there is what knows
  // it); for a topic without one, passing every question IS the finish.
  const hasLesson = useStore((s) => !!s.topic?.hasAtoms);
  const provider = useAi((s) => s.selectedProvider);
  const lang = useLang((s) => s.lang);
  // The verdict is read in the UI language; the answer may be spoken in the domain's own.
  const answerLang = useStore((s) => (s.topic ? domainById(domainOf(s.topic)).answerLang : undefined));
  const spoken = useStore((s) => (s.topic ? !!domainById(domainOf(s.topic)).spoken : false));
  // AI grading runs on the PC, so this one screen genuinely needs the network.
  const online = useOffline((s) => s.online);

  const qid = question.id;
  const stored = results[qid];

  const [draft, setDraft] = useState('');
  const answerRef = useRef<HTMLTextAreaElement>(null);
  const insertDictation = useDictationInsert(answerRef, setDraft);
  // Spoken domain: the last recording behind the answer, and how many words it gave.
  const [recording, setRecording] = useState<{ timing: SpeechTiming; words: number } | null>(null);
  const [stream, setStream] = useState('');
  const [liveScore, setLiveScore] = useState<number | null>(null);
  const [busy, setBusyState] = useState(false);
  const [evalError, setEvalError] = useState(false);
  const abortRef = useRef<AbortController | null>(null);

  // Abort an in-flight evaluation when the form unmounts (navigation etc.).
  useEffect(() => () => abortRef.current?.abort(), []);

  // When the question changes, show that question's saved answer + verdict.
  useEffect(() => {
    setDraft(stored?.answer ?? '');
    setRecording(null); // a saved answer is re-graded as typed unless it is recorded again
    setStream(stored?.evaluation ?? '');
    setLiveScore(stored?.score ?? null);
    setBusyState(false);
    setEvalError(false);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [qid]);

  function setBusy(value: boolean) {
    setBusyState(value);
    onBusyChange?.(value);
  }

  // Strict: answering a question shown in another language would be graded
  // against a question the learner did not actually read.
  const questionText = tlStrict(question.text, lang);

  // A spoken answer is said in one go: a new recording replaces it rather than
  // being inserted, or the pauses between takes would go unmeasured.
  function dictate(text: string, timing?: SpeechTiming) {
    if (!spoken) {
      insertDictation(text);
      return;
    }
    setDraft(text);
    setRecording(timing ? { timing, words: countWords(text) } : null);
  }

  // The recording still stands behind the text unless the text was rewritten.
  const delivery =
    spoken && recording && draft.trim() && countWords(draft) <= recording.words * MAX_EDIT_GROWTH + 5
      ? recording.timing
      : null;
  const capScore = (s: number) => (spoken && !delivery ? Math.min(s, WRITTEN_SCORE_CAP) : s);

  const displayedScore = busy ? liveScore : stored?.score ?? null;
  const passed = !busy && !!stored?.passed;
  const failed = !busy && stored != null && !stored.passed;

  async function evaluate() {
    // questionText is null when the topic lacks this language; the form renders
    // the empty state then, so there is nothing to grade.
    if (!draft.trim() || busy || questionText === null) return;
    const answer = draft;
    setStream('');
    setLiveScore(null);
    setBusy(true);
    setEvalError(false);
    let acc = '';
    let lastStatus = '';
    abortRef.current?.abort();
    const ctrl = new AbortController();
    abortRef.current = ctrl;
    try {
      await streamSse(
        '/api/assistant/evaluate',
        { topicId, question: questionText, answer, lang, provider, delivery },
        {
          signal: ctrl.signal,
          onAi: (line) => {
            const delta = parseTextDelta(line);
            if (!delta) return;
            acc += delta;
            setStream(stripScoreLine(acc));
            const s = parseScore(acc);
            if (s != null) setLiveScore(capScore(s));
          },
          onStatus: (s) => {
            lastStatus = s;
          },
          onDone: () => {
            setBusy(false);
            const parsed = parseScore(acc);
            const score = parsed == null ? null : capScore(parsed);
            const verdict = stripScoreLine(acc).trim();
            // A missing score (or an errored/empty run) means grading did not
            // actually happen. Surface it as a retryable failure instead of
            // silently recording a "fail" with no score and no feedback.
            if (lastStatus === 'error' || score == null) {
              setEvalError(true);
              return;
            }
            const isPassed = score >= PASS_SCORE;
            setResult(qid, { answer, evaluation: verdict, score, passed: isPassed });
            // Persist the answer (with full history) and pick up topic completion.
            const wasCompleted = alreadyCompleted;
            saveBossAnswer(topicId, {
              questionId: qid,
              questionText,
              answer,
              verdict,
              score,
              passed: isPassed,
            })
              .then((res) => {
                if (res.topicCompleted && !wasCompleted) {
                  markTopicCompleted();
                  if (!hasLesson) celebrateTopic();
                }
                if (isPassed) onPassed?.();
              })
              .catch(() => {
                /* persistence is best-effort */
              });
          },
        },
      );
    } catch (e) {
      if ((e as Error).name === 'AbortError') return; // unmounted mid-stream
      setStream((prev) => prev + `\n[error] ${(e as Error).message}`);
      setEvalError(true);
      setBusy(false);
    }
  }

  if (questionText === null) {
    return (
      <div className="boss-question-form">
        <MissingLanguage available={langsOf(question.text)} />
      </div>
    );
  }

  return (
    <div className="boss-question-form">
      <div className="boss-qhead">
        <span className="boss-question">{questionText}</span>
        <ScoreBadge score={displayedScore} lang={lang} />
      </div>

      <textarea
        ref={answerRef}
        rows={4}
        placeholder={ui('bossFightAnswerPlaceholder', lang)}
        value={draft}
        onChange={(e) => setDraft(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) evaluate();
        }}
        disabled={busy}
      />

      {spoken && (
        <div className="voice-note boss-spoken-note">
          {delivery
            ? `🎙 ${ui('spokenRecorded', lang)}: ${clock(delivery.speechEnd - delivery.speechStart)} · ` +
              `${Math.round(delivery.speechStart)} ${ui('secondsShort', lang)} ${ui('spokenStart', lang)} · ` +
              `${ui('spokenLongPauses', lang)}: ${delivery.gaps.filter((g) => g >= LONG_PAUSE_SECONDS).length}`
            : recording && draft.trim()
              ? ui('spokenTypedNow', lang)
              : ui('spokenAnswerNote', lang)}
        </div>
      )}

      {evalError && <div className="boss-verdict-pill fail">⚠️ {ui('evaluateFailed', lang)}</div>}

      {!evalError && (passed || failed) && (
        <div className={`boss-verdict-pill ${passed ? 'pass' : 'fail'}`}>
          {passed ? `✅ ${ui('passed', lang)}` : `🔁 ${ui('needMore', lang)}`}
          {failed && <span className="boss-pass-hint"> — {ui('passHint', lang)}</span>}
        </div>
      )}

      {stream && (
        <>
          <div className="boss-verdict-title">{ui('examinerVerdict', lang)}</div>
          <Markdown>{stream}</Markdown>
        </>
      )}

      {!online && <div className="boss-verdict-pill fail">📴 {ui('offlineBossUnavailable', lang)}</div>}

      <div className="boss-form-actions">
        <button className="primary" onClick={evaluate} disabled={busy || !draft.trim() || !online}>
          {busy ? ui('evaluating', lang) : stored ? ui('reEvaluate', lang) : ui('submitAnswer', lang)}
        </button>
        {online && (
          <VoiceInputButton
            question={questionText}
            disabled={busy}
            onText={dictate}
            speechLang={answerLang}
            timed={spoken}
          />
        )}
      </div>
    </div>
  );
}
