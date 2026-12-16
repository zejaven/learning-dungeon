import { useCallback, useEffect, useRef, useState } from 'react';
import {
  deleteFitCase,
  fetchFitCase,
  fetchFitCases,
  generateFitLesson,
  remapFitCase,
  sayInFitCase,
  settleFitProblem,
  type FitCase,
  type FitCaseSummary,
  type FitCaseView,
  type FitProblem,
} from '@app/engine/api';
import { useAi } from '@app/engine/aiStore';
import { genLanguages } from '@app/engine/genLangStore';
import { useGeneration } from '@app/engine/generationStore';
import { ui, useLang } from '@app/i18n';
import { GenerationView } from './GenerationView';
import { useBackdropClose } from './backdropClose';

interface Props {
  /** Open straight on the case of this lesson (from the topic's own button); otherwise the list. */
  topicId?: string;
  /** Open straight on this case (a link from the Job Search App). */
  caseId?: string;
  /** Called once a lesson run has finished successfully, with the topic's id. */
  onGenerated?: (topicId: string) => void;
  onClose: () => void;
}

const STATUS_ICON: Record<FitProblem['status'], string> = {
  OPEN: '💬',
  PROPOSED: '✋',
  ACCEPTED: '✅',
  NO_MATCH: '∅',
};

/**
 * The "company fit" workshop: for one vacancy, the company's main problems (found by the Job
 * Search App's deep research) and a discussion per problem about which of the candidate's own
 * experience answers it. The assistant opens each thread with what it found in the profile and
 * can only propose a story; the candidate answers, asks back, brings what the profile lacks, and
 * settles the thread. The lesson is generated from the case, and the case stays open: a thread
 * continued later, then "rebuild", writes the lesson again.
 */
export function FitWorkshop({ topicId, caseId: wanted, onGenerated, onClose }: Props) {
  const lang = useLang((s) => s.lang);
  const [list, setList] = useState<FitCaseSummary[] | null>(null);
  const [view, setView] = useState<FitCaseView | null>(null);
  const [problemId, setProblemId] = useState<string | null>(null);
  const [draft, setDraft] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [generating, setGenerating] = useState(false);
  const threadRef = useRef<HTMLDivElement>(null);
  const doneSeen = useRef(false);
  const taskKey = view ? `fit:${view.case.id}` : '';
  const task = useGeneration((s) => (taskKey ? s.tasks[taskKey] : undefined));

  const fitCase: FitCase | null = view?.case ?? null;
  const problem = fitCase?.problems.find((p) => p.id === problemId) ?? fitCase?.problems[0] ?? null;
  const waiting = !!fitCase && (fitCase.mapping === 'RUNNING' || fitCase.problems.some((p) => p.pending));

  const open = useCallback((id: string) => {
    setError('');
    fetchFitCase(id)
      .then((v) => {
        setView(v);
        setProblemId((current) => current ?? v.case.problems[0]?.id ?? null);
      })
      .catch((e: Error) => setError(e.message));
  }, []);

  useEffect(() => {
    fetchFitCases()
      .then((cases) => {
        setList(cases);
        const own = wanted
          ? cases.find((c) => c.id === wanted)
          : topicId
            ? cases.find((c) => c.topicId === topicId)
            : cases.length === 1
              ? cases[0]
              : undefined;
        if (own) open(own.id);
      })
      .catch((e: Error) => {
        setError(e.message);
        setList([]);
      });
  }, [topicId, wanted, open]);

  // The first pass and every reply are written in the background: watch the case while one is due.
  const caseId = fitCase?.id;
  useEffect(() => {
    if (!caseId || !waiting) return;
    const timer = window.setInterval(() => {
      fetchFitCase(caseId)
        .then(setView)
        .catch(() => undefined);
    }, 2500);
    return () => window.clearInterval(timer);
  }, [caseId, waiting]);

  const messageCount = problem?.messages.length ?? 0;
  useEffect(() => {
    threadRef.current?.scrollTo({ top: threadRef.current.scrollHeight });
  }, [problem?.id, messageCount, problem?.pending]);

  useEffect(() => {
    if (generating && task?.status === 'done' && !doneSeen.current && fitCase) {
      doneSeen.current = true;
      onGenerated?.(fitCase.topicId);
      open(fitCase.id);
    }
  }, [generating, task?.status, fitCase, onGenerated, open]);

  async function act(action: () => Promise<FitCaseView>) {
    setBusy(true);
    setError('');
    try {
      setView(await action());
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  function send() {
    const text = draft.trim();
    if (!fitCase || !problem || !text) return;
    setDraft('');
    void act(() => sayInFitCase(fitCase.id, problem.id, text, useAi.getState().selectedProvider, lang)).then(() =>
      undefined,
    );
  }

  async function generate() {
    if (!fitCase) return;
    const unsettled = fitCase.problems.filter((p) => p.status === 'OPEN' || p.status === 'PROPOSED').length;
    if (unsettled > 0 && !window.confirm(ui('fitGenerateOpenConfirm', lang).replace('{n}', String(unsettled)))) {
      return;
    }
    setError('');
    try {
      const ref = await generateFitLesson(fitCase.id, useAi.getState().selectedProvider, genLanguages());
      doneSeen.current = false;
      // A fresh slot: attach() keeps an existing one, and the finished run of a previous
      // generation would read as this one being done already.
      useGeneration.setState((s) => ({
        tasks: { ...s.tasks, [taskKey]: { taskId: ref.taskId, key: taskKey, status: 'running', message: '', log: [] } },
      }));
      setGenerating(true);
      useGeneration.getState().attach(ref.taskId, taskKey);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function remove(id: string) {
    if (!window.confirm(ui('fitDeleteConfirm', lang))) return;
    try {
      await deleteFitCase(id);
      setView(null);
      setProblemId(null);
      setList(await fetchFitCases());
    } catch (e) {
      setError((e as Error).message);
    }
  }

  const backdrop = useBackdropClose(onClose);
  const settled = fitCase ? fitCase.problems.filter((p) => p.status === 'ACCEPTED' || p.status === 'NO_MATCH').length : 0;
  const running = generating && task?.status === 'running';
  return (
    <div className="dialog-backdrop" {...backdrop}>
      <div className="dialog fit-dialog" onClick={(e) => e.stopPropagation()}>
        <div className="dialog-head">
          {fitCase && list && list.length > 1 && (
            <button
              title={ui('fitBack', lang)}
              onClick={() => {
                setView(null);
                setProblemId(null);
                setGenerating(false);
              }}
            >
              ←
            </button>
          )}
          <h2>
            {fitCase ? `${ui('fitTitle', lang)} — ${fitCase.company}${fitCase.role ? ` · ${fitCase.role}` : ''}` : ui('fitTitle', lang)}
          </h2>
          <button onClick={onClose}>✕</button>
        </div>
        <div className="dialog-body fit-body">
          {error && <div className="output error">{error}</div>}
          {!fitCase && list === null && <p className="home-hint">{ui('loading', lang)}</p>}
          {!fitCase && list && list.length === 0 && <p className="home-hint">{ui('fitEmpty', lang)}</p>}
          {!fitCase && list && list.length > 0 && (
            <div className="fit-cases">
              {list.map((c) => (
                <button key={c.id} className="fit-case-row" onClick={() => open(c.id)}>
                  <span className="fit-case-name">
                    {c.company}
                    {c.role ? ` · ${c.role}` : ''}
                  </span>
                  <span className="fit-case-meta">
                    {ui('fitCaseMeta', lang)
                      .replace('{settled}', String(c.accepted + c.noMatch))
                      .replace('{total}', String(c.problems))}
                    {c.hasTopic ? ` · ${ui('fitHasLesson', lang)}` : ''}
                  </span>
                </button>
              ))}
            </div>
          )}
          {fitCase && generating && <GenerationView taskKey={taskKey} />}
          {fitCase && !generating && (
            <div className="fit-main">
              <div className="fit-problems">
                {fitCase.mapping === 'RUNNING' && <p className="home-hint">{ui('fitMapping', lang)}</p>}
                {fitCase.mapping === 'FAILED' && (
                  <div className="fit-map-failed">
                    <span>{fitCase.mappingError || ui('fitMappingFailed', lang)}</span>
                    <button
                      disabled={busy}
                      onClick={() => void act(() => remapFitCase(fitCase.id, useAi.getState().selectedProvider, lang))}
                    >
                      {ui('fitMapAgain', lang)}
                    </button>
                  </div>
                )}
                {fitCase.problems.map((p) => (
                  <button
                    key={p.id}
                    className={`fit-problem${p.id === problem?.id ? ' active' : ''} ${p.status.toLowerCase()}`}
                    onClick={() => setProblemId(p.id)}
                  >
                    <span className="fit-problem-icon" title={ui(`fitStatus_${p.status}`, lang)}>
                      {p.pending ? '…' : STATUS_ICON[p.status]}
                    </span>
                    <span className="fit-problem-title">{p.title}</span>
                    {p.verdict && p.status !== 'ACCEPTED' && p.status !== 'NO_MATCH' && (
                      <span className={`fit-verdict ${p.verdict.toLowerCase()}`}>{ui(`fitVerdict_${p.verdict}`, lang)}</span>
                    )}
                  </button>
                ))}
              </div>
              {problem && (
                <div className="fit-thread-pane">
                  <div className="fit-problem-head">
                    <div className="fit-problem-name">
                      <span className="self-gap-badge">
                        {ui(problem.kind === 'ROLE' ? 'fitKindRole' : 'fitKindCompany', lang)}
                      </span>
                      <span className={`self-gap-badge${problem.basis === 'STATED' ? ' required' : ''}`}>
                        {ui(problem.basis === 'STATED' ? 'fitStated' : 'fitInferred', lang)}
                      </span>
                      {problem.title}
                    </div>
                    {problem.detail && <div className="self-gap-why">{problem.detail}</div>}
                    {problem.evidence && (
                      <div className="self-gap-why">
                        {ui('fitEvidence', lang)} {problem.evidence}
                      </div>
                    )}
                  </div>
                  <div className="fit-thread" ref={threadRef}>
                    {problem.messages.length === 0 && !problem.pending && (
                      <p className="home-hint">{ui(fitCase.mapping === 'RUNNING' ? 'fitMapping' : 'fitNoThread', lang)}</p>
                    )}
                    {problem.messages.map((m, i) => (
                      <div key={i} className={`fit-msg ${m.from}`}>
                        {m.text}
                      </div>
                    ))}
                    {problem.pending && <div className="fit-msg agent pending">{ui('fitThinking', lang)}</div>}
                    {problem.error && <div className="output error">{problem.error}</div>}
                  </div>
                  {problem.story && (
                    <div className={`fit-story ${problem.status.toLowerCase()}`}>
                      <b>
                        {ui(
                          problem.status === 'ACCEPTED'
                            ? 'fitStoryAccepted'
                            : problem.status === 'NO_MATCH'
                              ? 'fitStoryRefused'
                              : 'fitStoryProposed',
                          lang,
                        )}
                      </b>{' '}
                      {problem.story}
                    </div>
                  )}
                  <div className="fit-input">
                    <textarea
                      rows={2}
                      placeholder={ui('fitInputPh', lang)}
                      value={draft}
                      disabled={problem.pending || busy}
                      onChange={(e) => setDraft(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) send();
                      }}
                    />
                    <div className="fit-actions">
                      <button className="primary" disabled={problem.pending || busy || !draft.trim()} onClick={send}>
                        {ui('fitSend', lang)}
                      </button>
                      {problem.status !== 'ACCEPTED' && (
                        <button
                          disabled={problem.pending || busy || !problem.story}
                          title={ui('fitAcceptHint', lang)}
                          onClick={() => void act(() => settleFitProblem(fitCase.id, problem.id, 'accept'))}
                        >
                          {ui('fitAccept', lang)}
                        </button>
                      )}
                      {problem.status !== 'NO_MATCH' && (
                        <button
                          disabled={problem.pending || busy}
                          title={ui('fitNoMatchHint', lang)}
                          onClick={() => void act(() => settleFitProblem(fitCase.id, problem.id, 'no-match'))}
                        >
                          {ui('fitNoMatch', lang)}
                        </button>
                      )}
                      {(problem.status === 'ACCEPTED' || problem.status === 'NO_MATCH') && (
                        <button
                          disabled={problem.pending || busy}
                          onClick={() => void act(() => settleFitProblem(fitCase.id, problem.id, 'reopen'))}
                        >
                          {ui('fitReopen', lang)}
                        </button>
                      )}
                    </div>
                  </div>
                </div>
              )}
            </div>
          )}
        </div>
        <div className="dialog-foot">
          {fitCase && !generating && (
            <button className="fit-delete" onClick={() => void remove(fitCase.id)}>
              {ui('fitDelete', lang)}
            </button>
          )}
          {fitCase && (
            <span className="fit-progress">
              {ui('fitCaseMeta', lang)
                .replace('{settled}', String(settled))
                .replace('{total}', String(fitCase.problems.length))}
            </span>
          )}
          <button onClick={onClose}>{ui('close', lang)}</button>
          {fitCase && generating && !running && <button onClick={() => setGenerating(false)}>{ui('fitBackToThreads', lang)}</button>}
          {fitCase && !generating && (
            <button className="primary" disabled={waiting || busy} onClick={() => void generate()}>
              {ui(view?.hasTopic ? 'fitRebuild' : 'fitGenerate', lang)}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
