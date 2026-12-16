import { useEffect, useMemo, useRef, useState } from 'react';
import { buildAllCatalogs, buildCatalog, domainOfEntry, findCatalogEntry } from '@app/catalog';
import { DOMAINS, domainById, domainOf } from '@app/domains';
import { useAi } from '@app/engine/aiStore';
import { useBulk } from '@app/engine/bulkStore';
import { useDomain } from '@app/engine/domainStore';
import { fetchFitCases, startAtomsGeneration, type BulkKind } from '@app/engine/api';
import { genLanguages } from '@app/engine/genLangStore';
import { useGeneration } from '@app/engine/generationStore';
import { useReview, useReviewBadge } from '@app/engine/reviewStore';
import {
  navigate,
  routeForCheat,
  routeForLesson,
  routeForPractice,
  routeForQuestion,
  routeForReview,
  routeForRoadmap,
  routeForTree,
  useRoute,
} from '@app/engine/router';
import { useStore } from '@app/engine/store';
import { loadTopicView, saveTopicView } from '@app/engine/topicView';
import { useStyle } from '@app/engine/styleStore';
import { useVacancies } from '@app/engine/vacancyStore';
import { companiesOf, companyHas, linksOf, shownVacancies, vacancyNote } from '@app/vacancies';
import { VacancyLinks } from '@app/shell/VacancyLinks';
import { langsOf, tl, tlStrict, ui, useLang } from '@app/i18n';
import { LANG_CODES, langChip, langName } from '@app/languages';
import { entriesInTreeOrder, hasRoadmap, moduleIdOfEntry, moduleOfEntry } from '@app/roadmap';
import { AddQuestionDialog } from '@app/shell/AddQuestionDialog';
import { AddTopicDialog, addTopicKey } from '@app/shell/AddTopicDialog';
import { SelfGapsDialog } from '@app/shell/SelfGapsDialog';
import { FitWorkshop } from '@app/shell/FitWorkshop';
import type { GenerateBody } from '@app/engine/api';
import { AiNoteInput } from '@app/shell/AiNoteInput';
import { AiProviderSelector } from '@app/shell/AiProviderSelector';
import { AssistantDialog } from '@app/shell/AssistantDialog';
import { BossFightDialog } from '@app/shell/BossFightDialog';
import { BulkGenBar } from '@app/shell/BulkGenBar';
import { BulkGenDialog, type BulkCompany, type BulkRow } from '@app/shell/BulkGenDialog';
import { CategoryTree } from '@app/shell/CategoryTree';
import { CheatSheetPanel } from '@app/shell/CheatSheetPanel';
import { Celebration } from '@app/shell/Celebration';
import { GenerationView } from '@app/shell/GenerationView';
import { LangSwitcher } from '@app/shell/LangSwitcher';
import { LessonPanel } from '@app/shell/lesson/LessonPanel';
import { Markdown } from '@app/shell/Markdown';
import { SelectionAsk } from '@app/shell/SelectionAsk';
import { OfflineBadge } from '@app/shell/OfflineBadge';
import { RoadmapView } from '@app/shell/roadmap/RoadmapView';
import { SettingsButton } from '@app/shell/SettingsButton';
import { LanguageSelect } from '@app/shell/LanguageSelect';
import { MissingLanguage } from '@app/shell/MissingLanguage';
import { StyleSelector } from '@app/shell/StyleSelector';
import { ThemeSwitcher } from '@app/shell/ThemeSwitcher';
import { UsageBar } from '@app/shell/UsageBar';

/** The question last open per domain, for the map/theory switch. Lives as long as the tab. */
const lastQuestionByDomain: Record<string, string> = {};

/**
 * Home / catalog screen: a tree of interview questions on the left, theory (or a
 * "generate theory" action) on the right, or the roadmap map there while no
 * question is picked. The selected question lives in the URL
 * (`#/q/<id>`), so a refresh restores it; selecting a tree entry just navigates.
 * Generation is server-tracked, so a run started here keeps going and is shown
 * again the moment you return to the question (or reopen "Add topic").
 */
export function HomeScreen() {
  const lang = useLang((s) => s.lang);
  const topics = useStore((s) => s.topics);
  const topic = useStore((s) => s.topic);
  const loadingTopic = useStore((s) => s.loadingTopic);
  const topicsError = useStore((s) => s.topicsError);
  const runError = useStore((s) => s.runError);
  const theoryVersions = useStore((s) => s.theoryVersions);
  const activeVersionNo = useStore((s) => s.activeVersionNo);
  const generatingVersion = useStore((s) => s.generatingVersion);
  const addingLanguage = useStore((s) => s.addingLanguage);
  const addVersionLanguage = useStore((s) => s.addVersionLanguage);
  const setActiveVersion = useStore((s) => s.setActiveVersion);
  const regenerateTheory = useStore((s) => s.regenerateTheory);

  const route = useRoute();
  const startGen = useGeneration((s) => s.start);

  const [showAdd, setShowAdd] = useState(false);
  // The company-fit workshop: the list of cases (true), the case of one lesson (its topic id) or a
  // case linked from the Job Search App (`#/fit/<caseId>`).
  const [fitOpen, setFitOpen] = useState<string | true | { caseId: string } | null>(null);
  // Cases with a discussion not settled yet: the count on the 🤝 button, so a case the Job Search
  // App has just sent is seen without opening the workshop.
  const [fitWaiting, setFitWaiting] = useState(0);
  useEffect(() => {
    if (route.fit) setFitOpen({ caseId: route.fit });
  }, [route.fit]);
  useEffect(() => {
    if (fitOpen) return;
    fetchFitCases()
      .then((cases) => setFitWaiting(cases.filter((c) => c.open > 0 || (!c.hasTopic && c.problems > 0)).length))
      .catch(() => setFitWaiting(0));
  }, [fitOpen]);
  const [showAddQuestion, setShowAddQuestion] = useState(false);
  const [bulkKind, setBulkKind] = useState<BulkKind | null>(null);
  const [showBossFight, setShowBossFight] = useState(false);
  // A `me` generation waiting in its gaps step: a new topic, or a rebuild of the open one.
  const [selfGaps, setSelfGaps] = useState<
    { key: string; body: GenerateBody; rebuild: boolean } | null
  >(null);
  // Notes for the AI of the three generation rows; a new question starts them empty.
  const [topicNote, setTopicNote] = useState('');
  const [versionNote, setVersionNote] = useState('');
  const [lessonNote, setLessonNote] = useState('');
  const [showAssistant, setShowAssistant] = useState(false);
  // Text selected in the reference/lesson to pre-quote in the assistant.
  const [assistantQuote, setAssistantQuote] = useState<string | null>(null);
  const contentRef = useRef<HTMLDivElement>(null);

  function askAboutSelection(text: string) {
    setAssistantQuote(text);
    setShowAssistant(true);
  }

  function closeAssistant() {
    setShowAssistant(false);
    setAssistantQuote(null);
  }

  const manualQuestions = useStore((s) => s.manualQuestions);
  const domainId = useDomain((s) => s.domainId);
  const setDomain = useDomain((s) => s.setDomain);
  const domain = domainById(domainId);
  // The free-form generation is keyed per domain, so each domain tracks its own run.
  const addTask = useGeneration((s) => s.tasks[addTopicKey(domainId)]);

  // Bulk generation: the backend runs the loop; here we only know what is
  // missing in the active domain and whether a run exists (drives the strip).
  const selectedProvider = useAi((s) => s.selectedProvider);
  const bulkActive = useBulk((s) => !!s.status?.active);
  const bulkVisible = useBulk((s) => !!s.status?.run);
  const startBulkRun = useBulk((s) => s.start);
  const bulkMissing = useMemo(() => {
    // Walk the catalog in the exact order the tree renders it, so the generation
    // loop processes topics top to bottom as the user sees them.
    const ordered = entriesInTreeOrder(buildCatalog(topics, manualQuestions, domainId), domainId);
    const theory = ordered.filter(({ entry }) => !entry.topicId);
    const byId = new Map(topics.map((t) => [t.id, t]));
    const withTopic = ordered.flatMap(({ entry, group }) => {
      const topic = entry.topicId ? byId.get(entry.topicId) : undefined;
      return topic ? [{ topic, group, entry }] : [];
    });
    const atoms = withTopic.filter(({ topic }) => !topic.hasAtoms);
    // Tasks sit in a lesson chain, so they follow lessons; Java topics only.
    const tasks =
      domainId === 'java' ? withTopic.filter(({ topic }) => topic.hasAtoms && !topic.tasksDecided) : [];
    // A private topic's sheet is cut out of the topic itself, never generated.
    const cheats =
      domainId === 'me' || domainId === 'company' ? [] : withTopic.filter(({ topic }) => !topic.hasCheatSheet);
    return { theory, atoms, tasks, cheats };
  }, [topics, manualQuestions, domainId]);

  // What the bulk dialog chooses from, in tree order: each item's module (or category) and the
  // employers that picked it, among the vacancies the tree's company filter takes into account.
  const bulkVacancies = useVacancies((s) => s.vacancies);
  const bulkShowInactive = useVacancies((s) => s.showInactive);
  const bulkCompanyKey = useVacancies((s) => s.companyKey);
  const bulkChoice = useMemo(() => {
    if (!bulkKind) return { rows: [] as BulkRow[], companies: [] as BulkCompany[] };
    const all = companiesOf(shownVacancies(bulkVacancies, bulkShowInactive));
    const rows: BulkRow[] = bulkMissing[bulkKind].map(({ group, entry }) => ({
      groupId: group.id,
      groupName: tl(group.name, lang),
      companies: all.filter((c) => companyHas(c, entry)).map((c) => c.key),
    }));
    const used = new Set(rows.flatMap((r) => r.companies));
    const companies = all
      .filter((c) => used.has(c.key))
      .map((c) => ({ key: c.key, name: c.name, active: c.active }));
    return { rows, companies };
  }, [bulkKind, bulkMissing, bulkVacancies, bulkShowInactive, lang]);

  async function confirmBulk(
    kind: BulkKind,
    rowIndices: number[],
    endTime: string,
    maxPercent: number,
    maxWeeklyPercent: number,
  ) {
    const picked = <T,>(list: T[]) => rowIndices.map((i) => list[i]);
    const items =
      kind === 'theory'
        ? picked(bulkMissing.theory).map(({ categoryId: catId, entry: e }) => ({
            id: e.id,
            label: e.question,
            question: tl(e.question, lang),
            catalogId: e.id,
            categoryId: catId,
            difficulty: e.difficulty,
            style: useStyle.getState().instruction(),
            styleName: useStyle.getState().currentName(),
          }))
        : picked(bulkMissing[kind]).map(({ topic: t }) => ({ id: t.id, label: t.title }));
    const ok = await startBulkRun({
      kind,
      provider: 'claude',
      domainId,
      endTime,
      maxPercent,
      maxWeeklyPercent,
      items,
    });
    if (ok) setBulkKind(null);
  }
  // Resolve the route against every domain's catalog so deep links and
  // cross-links to another domain's topics keep working.
  const found = route.id
    ? findCatalogEntry(buildAllCatalogs(topics, manualQuestions), route.id)
    : null;
  const entry = found?.entry ?? null;
  const categoryId = found?.categoryId ?? '';

  // A deep link into another domain switches the app to that domain.
  const entryTopic = entry?.topicId ? topics.find((t) => t.id === entry.topicId) : undefined;
  // A question without a topic yet (a hand-added `me` one) belongs to the tree it is in.
  // Finding that tree builds every domain's catalogue, so it is not redone on each render.
  const entryId = entry?.id ?? null;
  const topiclessDomain = useMemo(
    () => (entryId && !entryTopic ? domainOfEntry(topics, manualQuestions, entryId) : null),
    [entryId, entryTopic, topics, manualQuestions],
  );
  const entryDomain = entryTopic ? domainOf(entryTopic) : topiclessDomain;
  useEffect(() => {
    if (entryDomain && entryDomain !== domainId) setDomain(entryDomain);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [entryDomain]);

  const theoryReady = entry?.topicId && topic?.id === entry.topicId && !loadingTopic;
  const catalogKey = entry ? `catalog:${entry.id}` : '';
  const genTask = useGeneration((s) => (catalogKey ? s.tasks[catalogKey] : undefined));

  // "Learn by micro-actions" lesson: default view of a topic that has one.
  const atomsKey = topic ? `atoms:${topic.id}` : '';
  const atomsTask = useGeneration((s) => (atomsKey ? s.tasks[atomsKey] : undefined));
  const lessonReady = !!(theoryReady && topic!.hasAtoms);
  // A plain `#/q/<id>` (a tree click, a link) opens the view picked last; an explicit one is remembered.
  const view = route.sub ?? loadTopicView();
  useEffect(() => {
    if (route.sub) saveTopicView(route.sub);
  }, [route.sub]);
  const showCheat = !!theoryReady && view === 'cheat';
  const showLesson = lessonReady && view === 'lesson';
  const selectTopic = useStore((s) => s.selectTopic);

  // When a lesson generation finishes, re-fetch the topic so hasAtoms flips
  // and the lesson replaces the theory view.
  useEffect(() => {
    if (atomsTask?.status === 'done' && topic && !topic.hasAtoms) void selectTopic(topic.id);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [atomsTask?.status]);

  // Review-pool badge for the header button; counts the active domain only.
  const reviewPending = useReviewBadge();
  const loadReviewPool = useReview((s) => s.loadPool);
  useEffect(() => {
    void loadReviewPool();
  }, [loadReviewPool]);

  async function generateLesson() {
    if (!topic) return;
    try {
      const ref = await startAtomsGeneration(
        topic.id,
        useAi.getState().selectedProvider,
        useStore.getState().activeVersionNo,
        'full',
        lessonNote.trim(),
        genLanguages(),
      );
      useGeneration.getState().attach(ref.taskId, ref.key);
    } catch {
      /* the button stays; retry is cheap */
    }
  }

  function generateForSelected() {
    if (!entry) return;
    const self = (entryDomain ?? domainId) === 'me';
    const body: GenerateBody = {
      // A question about the candidate is asked in English; the other languages only label the tree.
      question: self ? (entry.question.en ?? tl(entry.question, lang)) : tl(entry.question, lang),
      catalogId: entry.id,
      categoryId,
      difficulty: entry.difficulty,
      style: useStyle.getState().instruction(),
      styleName: useStyle.getState().currentName(),
      note: topicNote.trim(),
    };
    if (self) {
      setSelfGaps({ key: `catalog:${entry.id}`, body: { ...body, domainId: 'me' }, rebuild: false });
      return;
    }
    startGen(`catalog:${entry.id}`, body);
  }

  /** Writes the open `me` topic again from the profile as it is now, under the same id. */
  function rebuildSelfTopic() {
    if (!topic) return;
    setSelfGaps({
      key: `rebuild:${topic.id}`,
      body: {
        question: topic.bossFight[0]?.text.en ?? tl(topic.title, 'en'),
        domainId: 'me',
        replaceTopicId: topic.id,
      },
      rebuild: true,
    });
  }

  // A question that came with context (from the Job Search App) starts with it as the note:
  // what its vacancies sent (the filtered company's alone), else what it was added with.
  const vacancies = useVacancies((s) => s.vacancies);
  const showInactive = useVacancies((s) => s.showInactive);
  const companyKey = useVacancies((s) => s.companyKey);
  const startNote = entry
    ? vacancyNote(linksOf(entry, shownVacancies(vacancies, showInactive)), companyKey, entry.note)
    : '';
  useEffect(() => {
    setTopicNote(startNote);
  }, [entry?.id, startNote]);
  useEffect(() => {
    setVersionNote('');
    setLessonNote('');
  }, [entry?.id]);

  // The roadmap fills the detail panel whenever no question is picked, so the
  // landing page is the map instead of an empty panel.
  const mapAvailable = hasRoadmap(domainId);
  const showMap = !entry && mapAvailable;
  // Back from a question lands on its module; without a roadmap this is just '/'.
  const backRoute = routeForRoadmap(entry ? moduleIdOfEntry(entry) : undefined);
  // The map/theory switch in the tree header returns to the question last open
  // in this domain.
  useEffect(() => {
    if (entry) lastQuestionByDomain[domainId] = entry.id;
  }, [entry?.id, domainId]);
  const lastQuestionId = lastQuestionByDomain[domainId];
  // Phones show one panel. The map is the landing screen there too, but a
  // module picked on it (`moduleId`) or `#/tree` shows the tree instead.
  const hasDetail = !!entry || (showMap && route.map && !route.moduleId);

  const activeVersion = theoryVersions.find((v) => v.versionNo === activeVersionNo);
  const activeExplanation = activeVersion?.texts ?? topic?.explanation;

  return (
    <div className={`app${bulkVisible ? ' app-bulk' : ''}`}>
      <header className="header">
        <h1>
          {domain.icon} {tl(domain.title, lang)}
        </h1>
        {DOMAINS.length > 1 && (
          <div className="domain-tabs">
            {DOMAINS.map((d) => (
              <button
                key={d.id}
                className={`domain-tab${d.id === domainId ? ' active' : ''}`}
                title={tl(d.title, lang)}
                onClick={() => {
                  if (d.id !== domainId) {
                    setDomain(d.id);
                    navigate('/');
                  }
                }}
              >
                {d.icon}
              </button>
            ))}
          </div>
        )}
        <SettingsButton />
        <OfflineBadge />
        <div className="spacer" />
        <AiProviderSelector />
        <UsageBar />
        <ThemeSwitcher />
        <LangSwitcher />
        <button onClick={() => navigate(routeForReview())}>
          {ui('review', lang)}
          {reviewPending > 0 && <span className="review-badge">{reviewPending}</span>}
        </button>
        {/* Every domain can grow topics; the dialog generates into the open one. */}
        <button className="accent" onClick={() => setShowAdd(true)}>
          {addTask?.status === 'running' ? ui('generating', lang) : ui('addTopic', lang)}
        </button>
      </header>

      <BulkGenBar />

      {/* `has-detail` is what the single-column (mobile) profile keys off: with a
          question selected the tree steps aside for the theory/lesson panel. */}
      <div className={`home-main${hasDetail ? ' has-detail' : ''}`}>
        {/* Left: question catalog tree */}
        <section className="panel home-tree-panel">
          <div className="panel-title tree-panel-title">
            <span>{ui('catalogTitle', lang)}</span>
            <div className="tree-title-actions">
              {mapAvailable && entry && (
                <button className="tree-add-btn" title={ui('mapOpen', lang)} onClick={() => navigate(backRoute)}>
                  🗺
                </button>
              )}
              {/* A phone shows the tree alone after a module was picked: the way back to the map. */}
              {showMap && !hasDetail && (
                <button
                  className="tree-add-btn mobile-only"
                  title={ui('mapOpen', lang)}
                  onClick={() => navigate(routeForRoadmap())}
                >
                  🗺
                </button>
              )}
              {showMap && lastQuestionId && (
                <button
                  className="tree-add-btn"
                  title={ui('mapBackToQuestion', lang)}
                  onClick={() => navigate(routeForQuestion(lastQuestionId))}
                >
                  ↩
                </button>
              )}
              {selectedProvider === 'claude' && bulkMissing.theory.length > 0 && (
                <button
                  className="tree-add-btn desktop-only"
                  title={`${ui('bulkDialogTitleTheory', lang)} (${bulkMissing.theory.length})`}
                  disabled={bulkActive}
                  onClick={() => setBulkKind('theory')}
                >
                  📖
                </button>
              )}
              {selectedProvider === 'claude' && bulkMissing.atoms.length > 0 && (
                <button
                  className="tree-add-btn desktop-only"
                  title={`${ui('bulkDialogTitleAtoms', lang)} (${bulkMissing.atoms.length})`}
                  disabled={bulkActive}
                  onClick={() => setBulkKind('atoms')}
                >
                  ✨
                </button>
              )}
              {selectedProvider === 'claude' && bulkMissing.tasks.length > 0 && (
                <button
                  className="tree-add-btn desktop-only"
                  title={`${ui('bulkDialogTitleTasks', lang)} (${bulkMissing.tasks.length})`}
                  disabled={bulkActive}
                  onClick={() => setBulkKind('tasks')}
                >
                  💻
                </button>
              )}
              {selectedProvider === 'claude' && bulkMissing.cheats.length > 0 && (
                <button
                  className="tree-add-btn desktop-only"
                  title={`${ui('bulkDialogTitleCheats', lang)} (${bulkMissing.cheats.length})`}
                  disabled={bulkActive}
                  onClick={() => setBulkKind('cheats')}
                >
                  ⚡
                </button>
              )}
              {(domainId === 'me' || fitWaiting > 0) && (
                <button
                  className={`tree-add-btn${fitWaiting ? ' fit-waiting' : ''}`}
                  title={fitWaiting ? `${ui('fitTitle', lang)}: ${ui('fitWaiting', lang)} ${fitWaiting}` : ui('fitTitle', lang)}
                  onClick={() => setFitOpen(true)}
                >
                  🤝{fitWaiting > 0 && <span className="fit-count">{fitWaiting}</span>}
                </button>
              )}
              {domainId === 'java' && (
                <button
                  className="tree-add-btn"
                  title={ui('addQuestion', lang)}
                  onClick={() => setShowAddQuestion(true)}
                >
                  ＋
                </button>
              )}
            </div>
          </div>
          <div className="panel-body tree-body">
            <CategoryTree
              selectedId={entry?.id ?? null}
              revealModuleId={showMap ? route.moduleId : null}
              onSelect={(e) => navigate(routeForQuestion(e.id))}
            />
          </div>
        </section>

        {/* Right: theory or generate action */}
        <section className="panel home-theory-panel home-detail-panel">
          <div className="panel-title tree-panel-title">
            <button className="mobile-only panel-back-btn" onClick={() => navigate(backRoute)}>
              {ui('backToCatalog', lang)}
            </button>
            <span>
              {theoryReady
                ? tl(moduleOfEntry(entry!) ?? topic!.category, lang)
                : ui(showMap ? 'mapTitle' : 'theory', lang)}
            </span>
            {theoryReady && (
              <button
                className={`cheat-toggle-btn${showCheat ? ' active' : ''}`}
                title={ui(showCheat ? 'cheatClose' : 'cheatOpen', lang)}
                onClick={() => navigate(showCheat ? routeForLesson(entry!.id) : routeForCheat(entry!.id))}
              >
                ⚡ {ui('cheatShort', lang)}
              </button>
            )}
            {theoryReady && (
              <button
                className="theory-ask-btn"
                onClick={() => {
                  setAssistantQuote(null);
                  setShowAssistant(true);
                }}
              >
                {ui('askAI', lang)}
              </button>
            )}
          </div>
          {showMap && (
            <div className="panel-body roadmap-body">
              <RoadmapView domainId={domainId} moduleId={route.moduleId} />
            </div>
          )}
          <div className="panel-body" ref={contentRef} hidden={showMap}>
            {topicsError && <div className="output error">{topicsError}</div>}
            {entry && <VacancyLinks entry={entry} />}
            {!entry && !showMap && <p className="home-hint">{ui('selectQuestion', lang)}</p>}

            {entry && !entry.topicId && (
              <div className="home-generate">
                <div className="home-question">{tl(entry.question, lang)}</div>
                {genTask ? (
                  <GenerationView taskKey={catalogKey} />
                ) : (
                  <>
                    <p className="home-hint">{ui('noTheoryYet', lang)}</p>
                    <div className="gen-params">
                      <StyleSelector />
                      <LanguageSelect />
                    </div>
                    <AiNoteInput value={topicNote} onChange={setTopicNote} />
                    <button className="primary" onClick={generateForSelected}>
                      {ui('generateTheory', lang)}
                    </button>
                  </>
                )}
              </div>
            )}

            {entry?.topicId && !theoryReady && !runError && (
              <p className="home-hint">{ui('openingTheory', lang)}</p>
            )}
            {entry?.topicId && !theoryReady && runError && <div className="output error">{runError}</div>}

            {theoryReady && showLesson && <LessonPanel />}

            {showCheat && <CheatSheetPanel topic={topic!} />}

            {theoryReady && !showLesson && !showCheat && (
              <div className="home-theory">
                <div className="home-theory-actions">
                  {/* A company-fit lesson is rebuilt from its discussions, not from the gaps step. */}
                  {topic!.domainId === 'me' && topic!.id.startsWith('me-fit-') && (
                    <button title={ui('fitOpenHint', lang)} onClick={() => setFitOpen(topic!.id)}>
                      {ui('fitOpen', lang)}
                    </button>
                  )}
                  {topic!.domainId === 'me' && !topic!.id.startsWith('me-fit-') && (
                    <button title={ui('rebuildTopicHint', lang)} onClick={rebuildSelfTopic}>
                      {ui('rebuildTopic', lang)}
                    </button>
                  )}
                  {lessonReady && (
                    <button className="primary" onClick={() => navigate(routeForLesson(entry!.id))}>
                      {ui('backToLesson', lang)}
                    </button>
                  )}
                  {/* Boss Fight moves inside the lesson once one exists. */}
                  {topic!.mode === 'theory' ? (
                    !lessonReady
                    && topic!.bossFight.length > 0 && (
                      <button className="accent" onClick={() => setShowBossFight(true)}>
                        {ui('bossFight', lang)}
                      </button>
                    )
                  ) : (
                    // Trace missions are visual toy tasks the lesson replaces;
                    // sql/challenge/structural practice is real code and keeps
                    // its entry point. Trace workspaces stay reachable by the
                    // direct #/q/<id>/practice URL.
                    topic!.mode !== 'trace' && (
                      <button className="primary" onClick={() => navigate(routeForPractice(entry!.id))}>
                        {ui('goToPractice', lang)}
                      </button>
                    )
                  )}
                </div>

                {theoryVersions.length > 0 && (
                  <div className="version-bar">
                    <span className="style-label">{ui('version', lang)}</span>
                    <select
                      value={activeVersionNo}
                      onChange={(e) => setActiveVersion(Number(e.target.value))}
                    >
                      {theoryVersions.map((v) => (
                        <option key={v.versionNo} value={v.versionNo}>
                          v{v.versionNo} - {v.style} - {v.aiProvider || 'claude'}
                        </option>
                      ))}
                    </select>
                    <span
                      className="version-provider"
                      title={activeVersion?.aiModel || topic!.aiModel || ''}
                    >
                      {activeVersion?.aiProvider || topic!.aiProvider || 'claude'}
                    </span>
                    {/* Which languages this version carries, and a button per
                        missing one that translates it into this same version. */}
                    {langsOf(activeExplanation).map((code) => (
                      <span
                        key={code}
                        className={`version-lang${code === lang ? ' active' : ''}`}
                        title={langName(code)}
                      >
                        {langChip(code)}
                      </span>
                    ))}
                    {LANG_CODES.filter((code) => !langsOf(activeExplanation).includes(code)).map(
                      (code) => (
                        <button
                          key={code}
                          className="version-lang missing"
                          title={ui('addLanguage', lang)}
                          disabled={addingLanguage !== null}
                          onClick={() => addVersionLanguage(activeVersionNo, code)}
                        >
                          {addingLanguage === code ? '…' : `+${langChip(code)}`}
                        </button>
                      ),
                    )}
                    <StyleSelector />
                    <LanguageSelect />
                    <AiNoteInput value={versionNote} onChange={setVersionNote} />
                    <button
                      onClick={() =>
                        regenerateTheory(
                          useStyle.getState().instruction(),
                          useStyle.getState().currentName(),
                          versionNote.trim(),
                        )
                      }
                      disabled={generatingVersion}
                    >
                      {generatingVersion ? ui('generating', lang) : ui('generateVersion', lang)}
                    </button>
                  </div>
                )}

                {/* Lesson generation is its own row: it takes the same language
                    parameter as the version above, and crowding it next to Boss
                    Fight made two unrelated actions look like a pair. */}
                {!lessonReady && (
                  <div className="home-lesson-gen">
                    {atomsTask?.status === 'running' ? (
                      <span className="home-hint">{ui('generatingLesson', lang)}</span>
                    ) : (
                      <>
                        <LanguageSelect />
                        <AiNoteInput value={lessonNote} onChange={setLessonNote} />
                        <button
                          className="accent"
                          title={ui('lessonGenHint', lang)}
                          onClick={generateLesson}
                        >
                          {ui('generateLesson', lang)}
                        </button>
                      </>
                    )}
                  </div>
                )}

                {!lessonReady && atomsTask?.status === 'running' && <GenerationView taskKey={atomsKey} />}

                {tlStrict(activeExplanation, lang) === null ? (
                  <MissingLanguage
                    available={langsOf(activeExplanation)}
                    generating={addingLanguage !== null}
                    onGenerate={() => addVersionLanguage(activeVersionNo, lang)}
                  />
                ) : (
                  <Markdown className="markdown" assetBase={`/api/topics/${topic!.id}/assets`}>
                    {tlStrict(activeExplanation, lang)!}
                  </Markdown>
                )}
              </div>
            )}
          </div>
        </section>
      </div>

      {bulkKind && (
        <BulkGenDialog
          kind={bulkKind}
          rows={bulkChoice.rows}
          companies={bulkChoice.companies}
          initialCompany={bulkCompanyKey}
          groupsAreModules={hasRoadmap(domainId)}
          onConfirm={(rowIndices, endTime, maxPercent, maxWeeklyPercent) =>
            void confirmBulk(bulkKind, rowIndices, endTime, maxPercent, maxWeeklyPercent)
          }
          onClose={() => setBulkKind(null)}
        />
      )}
      {showAdd && <AddTopicDialog onClose={() => setShowAdd(false)} />}
      {selfGaps && (
        <SelfGapsDialog
          taskKey={selfGaps.key}
          body={selfGaps.body}
          title={ui(selfGaps.rebuild ? 'rebuildTopicTitle' : 'selfGapsTitle', lang)}
          closeOnStart={!selfGaps.rebuild}
          onDone={() => {
            const id = selfGaps.body.replaceTopicId;
            if (id) void useStore.getState().selectTopic(id);
          }}
          onClose={() => setSelfGaps(null)}
        />
      )}
      {fitOpen && (
        <FitWorkshop
          topicId={typeof fitOpen === 'string' ? fitOpen : undefined}
          caseId={typeof fitOpen === 'object' ? fitOpen.caseId : undefined}
          onGenerated={(id) => void useStore.getState().selectTopic(id)}
          onClose={() => {
            setFitOpen(null);
            if (route.fit) navigate(routeForTree());
          }}
        />
      )}
      {showAddQuestion && <AddQuestionDialog onClose={() => setShowAddQuestion(false)} />}
      {showBossFight && <BossFightDialog onClose={() => setShowBossFight(false)} />}
      {theoryReady && <SelectionAsk containerRef={contentRef} onAsk={askAboutSelection} />}
      {showAssistant && <AssistantDialog onClose={closeAssistant} quote={assistantQuote} />}
      <Celebration />
    </div>
  );
}
