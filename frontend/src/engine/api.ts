import type {
  AnalyzeResult,
  ChallengeResponse,
  ManualQuestion,
  ProjectFile,
  RunResult,
  SqlRunResponse,
  TheoryVersion,
  TopicDetail,
  TopicProgress,
  TopicSummary,
} from './traceTypes';
import type { AiProviderStatus } from './aiStore';
import type { TaskListItem, TaskRunResponse } from './codeTaskTypes';
import type { Localized } from '../i18n';
import type {
  AnswerValue,
  LearningAtoms,
  LessonState,
  ReviewItem,
  ReviewTopic,
} from './lessonTypes';
import { send } from './offline/outbox';

export interface AiProvidersResponse {
  defaultProvider: string;
  providers: AiProviderStatus[];
}

export async function fetchAiProviders(): Promise<AiProvidersResponse> {
  const res = await fetch('/api/ai/providers');
  if (!res.ok) throw new Error(`Failed to load AI providers (${res.status})`);
  return res.json();
}

export async function fetchTopics(): Promise<TopicSummary[]> {
  const res = await fetch('/api/topics');
  if (!res.ok) throw new Error(`Failed to load topics (${res.status})`);
  return res.json();
}

/** App self-update/restart capability + current commits-behind (settings gear). */
export interface SystemStatus {
  /** Running under the tray launcher, so it can rebuild+restart itself. */
  supervised: boolean;
  /** Source tree present next to the app, so a rebuild is possible. */
  canRebuild: boolean;
  /** A git checkout with an upstream, so "Update" can pull from GitHub. */
  canPull: boolean;
  /** Commits the upstream is ahead of local; -1 when unknown. */
  behind: number;
  /** Short HEAD sha (informational). */
  version: string;
  /** Unique per process start; a change means the server restarted. */
  bootId: string;
}

export async function fetchSystemStatus(): Promise<SystemStatus> {
  const res = await fetch('/api/system/status');
  if (!res.ok) throw new Error(`Failed to load system status (${res.status})`);
  return res.json();
}

/** Triggers a rebuild+restart. pull=true also pulls from GitHub first. Returns 202. */
export async function postSystemUpdate(pull: boolean): Promise<void> {
  const res = await fetch('/api/system/update', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ pull }),
  });
  if (!res.ok) throw new Error(`Update request refused (${res.status})`);
}

/** Hand-added catalog questions, merged into the tree by buildCatalog. */
export async function fetchQuestions(): Promise<ManualQuestion[]> {
  try {
    const res = await fetch('/api/questions');
    return res.ok ? res.json() : [];
  } catch {
    return [];
  }
}

/** A question the Job Search App's picker chose for a vacancy. */
export interface VacancyItem {
  /** A topic id or a catalogue entry id (`manual-N`). */
  ref: string;
  /** Why it was picked for this vacancy (model-written: shown as plain text). */
  reason: string | null;
  /** For an about-me question: this interview's context and what was sent to it. */
  note: string | null;
}

/** A vacancy the Job Search App prepares for (synced by that app, read-only here). */
export interface Vacancy {
  id: string;
  company: string;
  /** Two spellings of one employer share it, so they filter together. */
  companyKey: string;
  title: string | null;
  /** False once it is hired, declined, rejected or closed. */
  active: boolean;
  companyTopicId: string | null;
  items: VacancyItem[];
}

/** The vacancies behind the tree's company filter; none when the backend has no database. */
export async function fetchVacancies(): Promise<Vacancy[]> {
  try {
    const res = await fetch('/api/vacancies');
    return res.ok ? res.json() : [];
  } catch {
    return [];
  }
}

/** Adds a question; the AI classifies its category/difficulty and translates it. */
export async function addQuestion(text: string, provider: string): Promise<ManualQuestion> {
  const res = await fetch('/api/questions', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ text, provider }),
  });
  if (!res.ok) throw new Error(await res.text().catch(() => `Add failed (${res.status})`));
  return res.json();
}

export async function deleteQuestion(id: string): Promise<void> {
  await fetch(`/api/questions/${encodeURIComponent(id)}`, { method: 'DELETE' });
}

export async function fetchTopic(id: string): Promise<TopicDetail> {
  const res = await fetch(`/api/topics/${encodeURIComponent(id)}`);
  if (!res.ok) throw new Error(`Failed to load topic '${id}' (${res.status})`);
  return res.json();
}

export async function runCode(topicId: string, code: string): Promise<RunResult> {
  const res = await fetch('/api/run', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ topicId, code }),
  });
  if (!res.ok) throw new Error(`Run failed (${res.status})`);
  return res.json();
}

export interface UsageWindow {
  utilization: number;
  resetsAt: string | null;
}

export interface UsageSnapshot {
  providerId: string;
  providerName: string;
  installed: boolean;
  downloadUrl: string;
  available: boolean;
  session: UsageWindow | null;
  weekly: UsageWindow | null;
  error: string | null;
}

/** Current selected-provider usage/status for the header meter. */
export async function fetchUsage(provider: string): Promise<UsageSnapshot> {
  const res = await fetch(`/api/usage?provider=${encodeURIComponent(provider)}`);
  if (!res.ok) throw new Error(`Failed to load usage (${res.status})`);
  return res.json();
}

/** Runs a challenge topic's solution against its hidden tests; returns results + mission flags. */
export async function runChallenge(topicId: string, code: string): Promise<ChallengeResponse> {
  const res = await fetch('/api/challenge', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ topicId, code }),
  });
  if (!res.ok) throw new Error(`Test run failed (${res.status})`);
  return res.json();
}

/** The topic's code tasks with their progress; empty when it has none. */
export async function fetchCodeTasks(topicId: string): Promise<TaskListItem[]> {
  const res = await fetch(`/api/topics/${encodeURIComponent(topicId)}/code-tasks`);
  if (!res.ok) throw new Error(`Failed to load tasks (${res.status})`);
  return res.json();
}

/** Runs a learner's solution against a code task's hidden tests. */
export async function runCodeTask(topicId: string, taskId: string, code: string): Promise<TaskRunResponse> {
  const res = await fetch('/api/challenge/task', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ topicId, taskId, code }),
  });
  if (!res.ok) throw new Error(`Test run failed (${res.status})`);
  return res.json();
}

/**
 * Starts (or reuses) generating code tasks for the topic (key `tasks:<id>`).
 * They are added to the existing ones; only tasks that pass the server's check stay.
 */
export async function startTasksGeneration(topicId: string, provider: string, comment = ''): Promise<GenTaskRef> {
  const res = await fetch(`/api/challenge/tasks/${encodeURIComponent(topicId)}/generate`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ provider, comment }),
  });
  if (!res.ok) {
    const body = await res.json().catch(() => null);
    throw new Error(body?.error ?? `Task generation failed to start (${res.status})`);
  }
  return res.json();
}

/** Why the generator decided the topic needs no code tasks, or null. */
export async function fetchTasksNoneReason(topicId: string): Promise<string | null> {
  const res = await fetch(`/api/topics/${encodeURIComponent(topicId)}/code-tasks/none`);
  if (res.status !== 200) return null;
  const body = await res.json();
  return body.reason ?? null;
}

/** Runs a SQL topic's query against its seeded schema; returns the result + mission flags. */
export async function runSqlQuery(topicId: string, sql: string): Promise<SqlRunResponse> {
  const res = await fetch('/api/sql', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ topicId, sql }),
  });
  if (!res.ok) throw new Error(`SQL run failed (${res.status})`);
  return res.json();
}

/** Compiles (validity only) and analyzes a structural topic's project. */
export async function analyzeProject(topicId: string, files: ProjectFile[]): Promise<AnalyzeResult> {
  const res = await fetch('/api/analyze', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ topicId, files }),
  });
  if (!res.ok) throw new Error(`Analyze failed (${res.status})`);
  return res.json();
}

export async function fetchProgress(topicId: string): Promise<TopicProgress> {
  const res = await fetch(`/api/progress/${encodeURIComponent(topicId)}`);
  if (!res.ok) throw new Error(`Failed to load progress (${res.status})`);
  return res.json();
}

export async function saveMissions(topicId: string, missionIds: string[]): Promise<void> {
  await fetch(`/api/progress/${encodeURIComponent(topicId)}/missions`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ missionIds }),
  });
}

export interface SaveBossAnswerPayload {
  questionId: string;
  questionText: string;
  answer: string;
  verdict: string | null;
  score: number | null;
  passed: boolean;
}

export async function saveBossAnswer(
  topicId: string,
  payload: SaveBossAnswerPayload,
): Promise<{ topicCompleted: boolean }> {
  const res = await fetch(`/api/progress/${encodeURIComponent(topicId)}/boss-fight`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  if (!res.ok) throw new Error(`Failed to save answer (${res.status})`);
  return res.json();
}

/** One saved Ask-AI question and its answer (mirrors the backend AssistantQa). */
export interface AssistantQa {
  id: number;
  question: string;
  answer: string;
  createdAt: string;
}

/** A topic's Ask-AI history, oldest first. Best-effort: returns [] on failure. */
export async function fetchAssistantHistory(topicId: string): Promise<AssistantQa[]> {
  try {
    const res = await fetch(`/api/progress/${encodeURIComponent(topicId)}/assistant`);
    return res.ok ? res.json() : [];
  } catch {
    return [];
  }
}

/** Appends one asked question + answer; returns it with its generated id. */
export async function saveAssistantQa(
  topicId: string,
  payload: { question: string; answer: string },
): Promise<AssistantQa> {
  const res = await fetch(`/api/progress/${encodeURIComponent(topicId)}/assistant`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  if (!res.ok) throw new Error(`Failed to save question (${res.status})`);
  return res.json();
}

export async function deleteAssistantQa(topicId: string, id: number): Promise<void> {
  await fetch(`/api/progress/${encodeURIComponent(topicId)}/assistant/${id}`, { method: 'DELETE' });
}

export interface SseHandlers {
  onAi?: (raw: string) => void;
  onStatus?: (status: string, message: string) => void;
  onError?: (message: string) => void;
  onDone?: () => void;
  signal?: AbortSignal;
}

/** Reads a fetch Response as an SSE stream, dispatching named events. */
async function consumeSse(res: Response, handlers: SseHandlers): Promise<void> {
  if (!res.ok || !res.body) {
    handlers.onError?.(`Stream request failed (${res.status})`);
    return;
  }
  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';

  const dispatch = (rawEvent: string) => {
    let name = 'message';
    const dataLines: string[] = [];
    for (const line of rawEvent.split('\n')) {
      if (line.startsWith('event:')) name = line.slice(6).trim();
      else if (line.startsWith('data:')) dataLines.push(line.slice(5).replace(/^ /, ''));
    }
    const data = dataLines.join('\n');
    if (name === 'ai' || name === 'claude') {
      handlers.onAi?.(data);
    } else if (name === 'status') {
      try {
        const parsed = JSON.parse(data);
        handlers.onStatus?.(parsed.status, parsed.message);
      } catch {
        /* ignore */
      }
    }
  };

  // eslint-disable-next-line no-constant-condition
  while (true) {
    const { value, done } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let idx;
    while ((idx = buffer.indexOf('\n\n')) >= 0) {
      const rawEvent = buffer.slice(0, idx);
      buffer = buffer.slice(idx + 2);
      if (rawEvent.trim()) dispatch(rawEvent);
    }
  }
  handlers.onDone?.();
}

/**
 * Opens a POST request that streams Server-Sent Events. The browser EventSource
 * API is GET-only, so we read the stream manually and dispatch named events.
 */
export async function streamSse(url: string, body: unknown, handlers: SseHandlers): Promise<void> {
  const res = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify(body),
    signal: handlers.signal,
  });
  await consumeSse(res, handlers);
}

// --- Topic generation tasks (server-tracked, reconnectable) ---------------

export interface GenerateBody {
  question: string;
  provider?: string;
  catalogId?: string;
  categoryId?: string;
  difficulty?: number;
  /** Optional explanation-style instruction (analogy theme); '' / omitted = default. */
  style?: string;
  /** Display name of the chosen style (recorded in the topic), e.g. 'Sports'. */
  styleName?: string;
  /** Content languages to generate ('en'/'ru'); omitted = both. */
  languages?: string[];
  /** Optional note for the AI, appended to the prompt. */
  note?: string;
  /** Subject area the new topic belongs to; omitted = java. */
  domainId?: string;
  /** `me` only: write the topic even where the profile lacks facts (the gaps step was shown). */
  proceed?: boolean;
  /** `me` only: what the candidate answered in the gaps step. */
  answers?: SelfAnswer[];
  /** `me` only: the profile sections the gaps step chose. */
  profileRefs?: string[];
  /** `me` only: rebuild this existing topic under the same id. */
  replaceTopicId?: string;
}

/** A fact a `me` answer needs and the profile lacks. */
export interface SelfGap {
  question: string;
  why: string;
  required: boolean;
  /** A likely answer the profile gives grounds for; '' when there is none. */
  suggestion: string;
  basis: string;
}

export interface SelfAnswer {
  question: string;
  answer: string;
  unknown: boolean;
  approximate: boolean;
}

export interface SelfGapsResult {
  gaps: SelfGap[];
  refs: string[];
  /** false when the AI's reply could not be read: the gaps are unknown, not absent. */
  readable: boolean;
  /** The day of a stored check reused without asking the AI; null for a check run now. */
  checkedAt: string | null;
  /** The stored check read a profile that has changed since. */
  stale: boolean;
}

/**
 * The step before a `me` generation: what to ask the candidate. Takes about a minute, unless a
 * check of the same question is stored (then instant); `refresh` runs it again anyway.
 */
export async function fetchSelfGaps(body: {
  question: string;
  note?: string;
  provider?: string;
  languages?: string[];
  uiLanguage: string;
  replaceTopicId?: string;
  refresh?: boolean;
}): Promise<SelfGapsResult> {
  const res = await fetch('/api/topics/generate/me/gaps', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    const reason = await res
      .json()
      .then((b: { error?: string }) => b.error)
      .catch(() => undefined);
    throw new Error(reason || `Could not check the profile (${res.status})`);
  }
  return res.json();
}

/** Lists a topic's theory versions (v1 = on-disk, 2+ = restyled regenerations). */
export async function fetchVersions(topicId: string): Promise<TheoryVersion[]> {
  const res = await fetch(`/api/topics/${encodeURIComponent(topicId)}/versions`);
  if (!res.ok) return [];
  return res.json();
}

/** Regenerates the topic's explanation in a style, storing it as a new version. */
export async function regenerateVersion(
  topicId: string,
  style: string,
  styleName: string,
  provider: string,
  languages?: string[],
  note?: string,
): Promise<TheoryVersion> {
  const res = await fetch(`/api/topics/${encodeURIComponent(topicId)}/versions`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ style, styleName, provider, languages, note }),
  });
  if (!res.ok) throw new Error(await res.text().catch(() => `Regenerate failed (${res.status})`));
  return res.json();
}

/** Translates an existing version into one more language, in place. */
export async function addVersionLanguage(
  topicId: string,
  versionNo: number,
  lang: string,
  provider: string,
): Promise<void> {
  const res = await fetch(
    `/api/topics/${encodeURIComponent(topicId)}/versions/${versionNo}/languages`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ lang, provider }),
    },
  );
  if (!res.ok) throw new Error(await res.text().catch(() => `Translation failed (${res.status})`));
}

export interface StyleDto {
  name: string;
  instruction: string;
}

/** User-saved generation styles (built-in presets live on the frontend). */
export async function fetchStyles(): Promise<StyleDto[]> {
  try {
    const res = await fetch('/api/styles');
    return res.ok ? res.json() : [];
  } catch {
    return [];
  }
}

export async function saveStyle(style: StyleDto): Promise<void> {
  await fetch('/api/styles', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(style),
  });
}

export async function deleteStyle(name: string): Promise<void> {
  await fetch(`/api/styles/${encodeURIComponent(name)}`, { method: 'DELETE' });
}

export interface GenTaskRef {
  taskId: string;
  key: string;
  status: string;
}

/** Starts (or reuses) a generation task; returns its id + key. */
export async function startGeneration(body: GenerateBody): Promise<GenTaskRef> {
  const res = await fetch('/api/topics/generate', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    // A refusal carries its reason (e.g. the `me` domain without a profile snapshot).
    const reason = await res
      .json()
      .then((b: { error?: string }) => b.error)
      .catch(() => undefined);
    throw new Error(reason || `Failed to start generation (${res.status})`);
  }
  return res.json();
}

/** Stops a running generation (topic, lesson or code tasks); false when it had already ended. */
export async function cancelGeneration(taskId: string): Promise<boolean> {
  const res = await fetch(`/api/topics/generate/${encodeURIComponent(taskId)}/cancel`, { method: 'POST' });
  if (!res.ok) throw new Error(`Failed to stop generation (${res.status})`);
  return (await res.json()).cancelled === true;
}

/** Lists generation tasks still running, so the UI can reattach after a reload. */
export async function fetchActiveGenerations(): Promise<GenTaskRef[]> {
  const res = await fetch('/api/topics/generate/active');
  if (!res.ok) return [];
  return res.json();
}

/** Attaches to a task's event stream (replays its history, then live events). */
export async function streamGenerationEvents(
  taskId: string,
  handlers: SseHandlers,
): Promise<void> {
  const res = await fetch(`/api/topics/generate/${encodeURIComponent(taskId)}/events`, {
    method: 'GET',
    headers: { Accept: 'text/event-stream' },
    signal: handlers.signal,
  });
  await consumeSse(res, handlers);
}

// --- "Learn by micro-actions" lesson ---------------------------------------

/** The topic's learning atoms, or null when no lesson has been generated yet. */
export async function fetchAtoms(topicId: string): Promise<LearningAtoms | null> {
  const res = await fetch(`/api/topics/${encodeURIComponent(topicId)}/atoms`);
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`Failed to load lesson (${res.status})`);
  return res.json();
}

export async function fetchLessonState(topicId: string): Promise<LessonState | null> {
  const res = await fetch(`/api/lesson/${encodeURIComponent(topicId)}/state`);
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`Failed to load lesson state (${res.status})`);
  return res.json();
}

export interface ExerciseAnswerPayload {
  exerciseId: string;
  atomId: string;
  unitId: string;
  /** 'lesson' | 'review' */
  context: string;
  answer: AnswerValue;
  correct: boolean;
}

/**
 * Best-effort append-only answer log; a failure never blocks the lesson flow.
 * Offline the write goes to the outbox instead, which also lets a cold start
 * restore answers the server has not seen yet.
 */
export async function saveExerciseAnswer(topicId: string, payload: ExerciseAnswerPayload): Promise<void> {
  const answerJson = JSON.stringify(payload.answer);
  const ts = Date.now();
  await send({
    kind: 'lesson-answer',
    url: `/api/lesson/${encodeURIComponent(topicId)}/answer`,
    // answeredAt: a practice answer enrolls the exercise in spaced repetition,
    // and its first repetition must be timed from now, not from whenever an
    // offline queue finally drains.
    body: { ...payload, answer: undefined, answerJson, answeredAt: new Date(ts).toISOString() },
    topicId,
    answer: { exerciseId: payload.exerciseId, answerJson, correct: payload.correct },
    ts,
  });
}

/** Recomputes lesson completion from the persisted answers + boss passes. */
/** `topicCompleted` can lag behind the lesson: a topic with code tasks also waits for them. */
export async function recomputeLesson(
  topicId: string,
): Promise<{ lessonCompleted: boolean; topicCompleted: boolean }> {
  const res = await fetch(`/api/lesson/${encodeURIComponent(topicId)}/recompute`, { method: 'POST' });
  if (!res.ok) throw new Error(`Failed to recompute lesson (${res.status})`);
  const body = await res.json();
  return { lessonCompleted: !!body.lessonCompleted, topicCompleted: !!body.topicCompleted };
}

/** Starts (or reuses) the atoms-generation task for the topic (key `atoms:<id>`). */
export async function startAtomsGeneration(
  topicId: string,
  provider: string,
  versionNo: number,
  mode: 'full' | 'augment' = 'full',
  comment = '',
  languages?: string[],
): Promise<GenTaskRef> {
  const res = await fetch(`/api/topics/${encodeURIComponent(topicId)}/atoms/generate`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ provider, versionNo, mode, comment, languages }),
  });
  if (!res.ok) throw new Error(`Failed to start lesson generation (${res.status})`);
  return res.json();
}

// --- Cheat sheets ------------------------------------------------------------

/**
 * A topic's cheat sheet. `file`: generated (or hand-written); `sections`: a private
 * topic's short answer and key facts; `atoms`: the lesson's summaries until one is
 * generated; `none`. `stale`: languages whose explanation changed since the sheet.
 */
export interface CheatSheet {
  source: 'file' | 'sections' | 'atoms' | 'none';
  texts: Record<string, string>;
  stale: string[];
}

export async function fetchCheatSheet(topicId: string): Promise<CheatSheet> {
  const res = await fetch(`/api/topics/${encodeURIComponent(topicId)}/cheatsheet`);
  if (!res.ok) throw new Error(`Failed to load the cheat sheet (${res.status})`);
  return res.json();
}

/** Starts (or reuses) the cheat sheet generation (key `cheat:<id>`). */
export async function startCheatSheetGeneration(
  topicId: string,
  provider: string,
  comment = '',
  languages?: string[],
): Promise<GenTaskRef> {
  const res = await fetch(`/api/topics/${encodeURIComponent(topicId)}/cheatsheet/generate`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ provider, comment, languages }),
  });
  if (!res.ok) {
    const body = await res.json().catch(() => null);
    throw new Error(body?.error ?? `Cheat sheet generation failed to start (${res.status})`);
  }
  return res.json();
}

// --- Bulk generation (backend-side loop over missing theory/lessons) --------

export type BulkKind = 'theory' | 'atoms' | 'tasks' | 'cheats';
export type BulkItemStatus = 'pending' | 'running' | 'done' | 'error' | 'skipped';

/** One unit of work; theory items carry the same fields startGeneration takes. */
export interface BulkItemInput {
  id: string;
  label: Localized;
  question?: string;
  catalogId?: string;
  categoryId?: string;
  difficulty?: number;
  style?: string;
  styleName?: string;
}

export interface BulkItemView {
  id: string;
  label: Localized;
  status: BulkItemStatus;
  taskKey: string | null;
}

export interface BulkRunView {
  kind: BulkKind;
  domainId: string;
  provider: string;
  /** Null in continuous mode (no deadline). */
  endTime: string | null;
  maxPercent: number;
  maxWeeklyPercent: number;
  items: BulkItemView[];
  currentIndex: number;
  phase: string;
  waitUntil: string | null;
  stopRequested: boolean;
  startedAt: string;
  finishedAt: string | null;
  utilization: number | null;
  resetsAt: string | null;
  maxDeltaObserved: number | null;
  weeklyUtilization: number | null;
  weeklyResetsAt: string | null;
}

export interface BulkStatus {
  active: boolean;
  run: BulkRunView | null;
}

export interface StartBulkBody {
  kind: BulkKind;
  provider: string;
  domainId: string;
  /**
   * Time-of-day "HH:mm"; already past today means tomorrow. Empty = continuous
   * mode: run until the items run out or the user stops, keeping every 5-hour
   * window under maxPercent.
   */
  endTime: string;
  /** Cap for the 5-hour window. */
  maxPercent: number;
  /** Cap for the 7-day window; reaching it ends the run instead of pausing. */
  maxWeeklyPercent: number;
  items: BulkItemInput[];
  /** Content languages to generate ('en'/'ru'); omitted = both. */
  languages?: string[];
}

/** Starts the bulk loop; throws with the server's message on 400/409. */
export async function startBulk(body: StartBulkBody): Promise<BulkStatus> {
  const res = await fetch('/api/bulk/start', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) {
    const err = await res.json().catch(() => null);
    throw new Error(err?.error ?? `Failed to start bulk generation (${res.status})`);
  }
  return res.json();
}

export async function fetchBulkStatus(): Promise<BulkStatus> {
  const res = await fetch('/api/bulk/status');
  if (!res.ok) throw new Error(`Failed to load bulk status (${res.status})`);
  return res.json();
}

/** Graceful stop: the in-flight generation finishes before the run ends. */
export async function stopBulk(): Promise<BulkStatus> {
  const res = await fetch('/api/bulk/stop', { method: 'POST' });
  if (!res.ok) throw new Error(`Failed to stop bulk generation (${res.status})`);
  return res.json();
}

/** Clears a finished run so the strip disappears. */
export async function dismissBulk(): Promise<void> {
  await fetch('/api/bulk/dismiss', { method: 'POST' });
}

// --- Global review ----------------------------------------------------------

/** Topics with pooled exercises, each flagged whether it participates in review. */
export async function fetchReviewTopics(): Promise<ReviewTopic[]> {
  const res = await fetch('/api/review/topics');
  if (!res.ok) throw new Error(`Failed to load review topics (${res.status})`);
  return res.json();
}

export async function setReviewTopicEnabled(topicId: string, enabled: boolean): Promise<void> {
  await send({
    kind: 'review-topic',
    url: `/api/review/topics/${encodeURIComponent(topicId)}`,
    body: { enabled },
    topicId,
    ts: Date.now(),
  });
}

/**
 * Every pooled exercise with its place on the repetition ladder — mastered ones
 * and disabled topics included. The client decides what is due against its own
 * clock, which is what keeps this response cacheable for offline review.
 */
export async function fetchReviewList(): Promise<ReviewItem[]> {
  const res = await fetch('/api/review/list');
  if (!res.ok) throw new Error(`Failed to load review list (${res.status})`);
  return res.json();
}

/**
 * Records a review answer and moves the exercise along the repetition ladder.
 * Grading already happened on the client, so this is pure persistence and can
 * wait in the outbox until the backend is reachable.
 *
 * `answeredAt` is what makes an answer given offline schedule from when it was
 * actually given rather than from when the queue finally drained; `answerId`
 * makes a redelivery a no-op, since the outbox abandons a request after 8s and
 * keeps it queued even when the server did process it.
 */
export async function markReviewAnswer(
  topicId: string,
  exerciseId: string,
  correct: boolean,
): Promise<void> {
  const ts = Date.now();
  await send({
    kind: 'review-answer',
    url: '/api/review/answer',
    body: {
      topicId,
      exerciseId,
      correct,
      answeredAt: new Date(ts).toISOString(),
      answerId: newAnswerId(),
    },
    topicId,
    ts,
  });
}

/**
 * Puts every exercise back on the first rung of the ladder.
 *
 * Deliberately NOT queued through the outbox: this is a destructive wipe, and
 * one sitting in an offline queue would land an hour later — after a review
 * session — and silently discard it. It is online-only and fails loudly.
 */
export async function restartReviewAll(): Promise<void> {
  const res = await fetch('/api/review/restart', { method: 'POST' });
  if (!res.ok) throw new Error(`Failed to reset the repetition schedule (${res.status})`);
}

/** Identity of one answer, so a replayed outbox entry is ignored server-side. */
function newAnswerId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

// --- Voice input (Boss Fight answers) ---------------------------------------
// Online-only like AI grading: the UI needs the text back, so nothing queues.

export interface VoiceStatus {
  available: boolean;
  reason: string;
}

export async function fetchVoiceStatus(): Promise<VoiceStatus> {
  const res = await fetch('/api/voice/status');
  if (!res.ok) throw new Error(`Voice status failed (${res.status})`);
  return res.json();
}

/** Starts loading the model for `lang` while the user is still speaking. Best-effort. */
export function warmupVoice(lang: string): void {
  void fetch('/api/voice/warmup', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ lang }),
  }).catch(() => {});
}

/** The text spoken in `audio`; `question` helps spell its terms. */
/**
 * When the words of a recording were spoken, in seconds from its start
 * (backend `voice/SpeechTiming`). `gaps` are the silences between words of a
 * second or more.
 */
export interface SpeechTiming {
  audioSeconds: number;
  speechStart: number;
  speechEnd: number;
  gaps: number[];
}

export interface Transcript {
  text: string;
  /** Only when asked for (`timed`) and some word was heard. */
  timing?: SpeechTiming;
}

export async function transcribeVoice(
  audio: Blob,
  lang: string,
  question: string,
  timed = false,
): Promise<Transcript> {
  const form = new FormData();
  const ext = audio.type.includes('mp4') ? 'mp4' : audio.type.includes('ogg') ? 'ogg' : 'webm';
  form.append('audio', audio, `answer.${ext}`);
  form.append('lang', lang);
  form.append('question', question);
  if (timed) form.append('timing', 'true');
  const res = await fetch('/api/voice/transcribe', { method: 'POST', body: form });
  const body = await res.json().catch(() => null);
  if (!res.ok) throw new Error(body?.error ?? `Transcription failed (${res.status})`);
  return { text: body?.text ?? '', timing: body?.timing ?? undefined };
}

// --- Company fit: a company's problems tied to the candidate's experience -----------------

export interface FitMessage {
  from: 'agent' | 'me';
  text: string;
  at: string;
}

export interface FitProblem {
  id: string;
  title: string;
  detail: string;
  evidence: string;
  basis: 'STATED' | 'INFERRED';
  kind: 'ROLE' | 'COMPANY';
  /** The first pass's verdict; null until it has run. */
  verdict: 'STRONG' | 'PARTIAL' | 'NONE' | null;
  /** The story as it stands: proposed by the assistant, accepted by the candidate. */
  story: string | null;
  status: 'OPEN' | 'PROPOSED' | 'ACCEPTED' | 'NO_MATCH';
  messages: FitMessage[];
  /** The assistant is writing its reply. */
  pending: boolean;
  error: string | null;
}

export interface FitCase {
  id: string;
  vacancyId: number;
  company: string;
  role: string;
  problems: FitProblem[];
  mapping: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  mappingError: string | null;
  topicId: string;
  updatedAt: string;
}

export interface FitCaseSummary {
  id: string;
  company: string;
  role: string;
  mapping: FitCase['mapping'];
  problems: number;
  accepted: number;
  noMatch: number;
  open: number;
  topicId: string;
  hasTopic: boolean;
  updatedAt: string;
}

export interface FitCaseView {
  case: FitCase;
  hasTopic: boolean;
}

async function fitCall<T>(path: string, method: 'GET' | 'POST' | 'DELETE', body?: unknown): Promise<T> {
  const res = await fetch(`/api/fit/cases${path}`, {
    method,
    headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!res.ok) {
    const reason = await res
      .json()
      .then((b: { error?: string }) => b.error)
      .catch(() => undefined);
    throw new Error(reason || `Request failed (${res.status})`);
  }
  return res.status === 204 ? (undefined as T) : res.json();
}

export const fetchFitCases = () => fitCall<FitCaseSummary[]>('', 'GET');
export const fetchFitCase = (id: string) => fitCall<FitCaseView>(`/${id}`, 'GET');
export const deleteFitCase = (id: string) => fitCall<void>(`/${id}`, 'DELETE');
/** Runs the first pass again for the problems it left without a thread. */
export const remapFitCase = (id: string, provider: string, uiLanguage: string) =>
  fitCall<FitCaseView>(`/${id}/map`, 'POST', { provider, uiLanguage });
/** The candidate's message; the reply arrives in the case (`pending` until then). */
export const sayInFitCase = (id: string, problemId: string, text: string, provider: string, uiLanguage: string) =>
  fitCall<FitCaseView>(`/${id}/problems/${problemId}/messages`, 'POST', { text, provider, uiLanguage });
export const settleFitProblem = (id: string, problemId: string, how: 'accept' | 'no-match' | 'reopen') =>
  fitCall<FitCaseView>(`/${id}/problems/${problemId}/${how}`, 'POST');
/** Generates the lesson, or rebuilds it when it exists; follow the task like any generation. */
export const generateFitLesson = (id: string, provider: string, languages: string[]) =>
  fitCall<GenTaskRef>(`/${id}/generate`, 'POST', { provider, languages });
