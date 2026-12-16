import { create } from 'zustand';
import { DEFAULT_UI_LANG, FALLBACK_LANG, LANG_CODES, isUiLang, type Lang } from './languages';

export type { Lang };
/** Interface languages, in registry order. */
export const LANGS: Lang[] = LANG_CODES;

/**
 * A string in the languages it exists in. Keys are language codes, so a value
 * may carry one language, all of them, or any subset — `{ en, ru }` literals
 * stay valid.
 */
export type Localized = Partial<Record<Lang, string>>;

/**
 * Reads a LABEL: the active language, else any language the value has. Use for
 * titles, categories, summaries and anything that must render something rather
 * than nothing. For body text use {@link tlStrict}, which reports the gap.
 */
export function tl(value: Localized | string | null | undefined, lang: Lang): string {
  if (value == null) return '';
  if (typeof value === 'string') return value;
  if (value[lang]) return value[lang] as string;
  for (const code of LANG_CODES) {
    if (value[code]) return value[code] as string;
  }
  return '';
}

/**
 * Reads BODY content: only the active language, or null when it is missing, so
 * the caller can show the "not available in this language" state instead of
 * silently rendering another language.
 */
export function tlStrict(value: Localized | string | null | undefined, lang: Lang): string | null {
  if (value == null) return null;
  if (typeof value === 'string') return value;
  const text = value[lang];
  return text && text.trim() ? text : null;
}

/** Reads a per-language list leniently (accepted answers, word-bank tokens). */
export function tlList(
  value: Partial<Record<Lang, string[]>> | null | undefined,
  lang: Lang,
): string[] {
  if (value == null) return [];
  if (value[lang]?.length) return value[lang] as string[];
  for (const code of LANG_CODES) {
    if (value[code]?.length) return value[code] as string[];
  }
  return [];
}

/** The languages a value actually carries, in registry order. */
export function langsOf(
  value: Localized | Partial<Record<Lang, string[]>> | null | undefined,
): Lang[] {
  if (value == null) return [];
  return LANG_CODES.filter((code) => {
    const v = (value as Record<string, unknown>)[code];
    return Array.isArray(v) ? v.length > 0 : typeof v === 'string' && v.trim().length > 0;
  });
}

interface LangState {
  lang: Lang;
  setLang: (lang: Lang) => void;
}

const stored = typeof localStorage !== 'undefined' ? localStorage.getItem('lang') : null;

export const useLang = create<LangState>((set) => ({
  lang: isUiLang(stored) ? stored : DEFAULT_UI_LANG,
  setLang: (lang) => {
    try {
      localStorage.setItem('lang', lang);
    } catch {
      /* ignore */
    }
    set({ lang });
  },
}));

/** Fixed UI chrome strings. The app name is intentionally not translated. */
const UI: Record<string, Localized> = {
  stepPattern: { en: 'Step {0} / {1}', ru: 'Шаг {0} / {1}' },
  questionPattern: { en: 'Question {0} / {1}', ru: 'Вопрос {0} / {1}' },
  status_running: { en: 'running', ru: 'выполняется' },
  status_done: { en: 'done', ru: 'готово' },
  status_error: { en: 'error', ru: 'ошибка' },
  askAI: { en: '💬 Ask AI', ru: '💬 Спросить ИИ' },
  askAbout: { en: 'Ask AI about ', ru: 'Спросить ИИ про ' },
  askAboutSelection: { en: 'Ask AI about the selected text', ru: 'Спросить ИИ про выделенный текст' },
  addTopic: { en: '＋ Add topic', ru: '＋ Добавить тему' },
  toggleTheme: { en: 'Toggle light/dark theme', ru: 'Переключить светлую/тёмную тему' },
  noTopics: { en: 'No topics yet', ru: 'Пока нет тем' },
  run: { en: '▶ Run', ru: '▶ Запустить' },
  running: { en: 'running…', ru: 'выполняется…' },
  reset: { en: '↺ Reset', ru: '↺ Сброс' },
  explanation: { en: 'Explanation', ru: 'Объяснение' },
  visualization: { en: 'Visualization', ru: 'Визуализация' },
  missions: { en: 'Missions', ru: 'Миссии' },
  loading: { en: 'Loading…', ru: 'Загрузка…' },
  prev: { en: '◀ Prev', ru: '◀ Назад' },
  next: { en: 'Next ▶', ru: 'Вперёд ▶' },
  noSteps: { en: 'No steps yet', ru: 'Пока нет шагов' },
  eventLogTitle: { en: 'Event log — click a step', ru: 'Журнал событий — кликните шаг' },
  eventLogEmpty: {
    en: 'Run the code to see what happens, step by step.',
    ru: 'Запустите код, чтобы увидеть, что происходит, шаг за шагом.',
  },
  genLangsLabel: { en: 'Languages', ru: 'Языки' },
  allLanguages: { en: 'All', ru: 'Все' },
  addLanguage: { en: 'Generate this language', ru: 'Сгенерировать этот язык' },
  noContentInLang: {
    en: 'This topic has no text in {0} yet.',
    ru: 'У этой темы пока нет текста на языке {0}.',
  },
  showInLang: { en: 'Show in {0}', ru: 'Показать на {0}' },
  generateInLang: { en: '✨ Generate in {0}', ru: '✨ Сгенерировать на {0}' },
  generatingInLang: { en: 'Generating…', ru: 'Генерируется…' },
  errorBoundary: {
    en: 'Something went wrong while rendering this panel.',
    ru: 'Что-то пошло не так при отрисовке этой панели.',
  },
  errorRetry: { en: 'Try again', ru: 'Повторить' },
  noVisualizer: {
    en: 'No visualizer for this topic; showing the event log only.',
    ru: 'Для этой темы нет визуализатора; показан только журнал событий.',
  },
  empty: { en: 'empty', ru: 'пусто' },
  close: { en: 'Close', ru: 'Закрыть' },
  assistantPlaceholder: {
    en: 'e.g. Why does a mutable key break get()?',
    ru: 'например: Почему изменяемый ключ ломает get()?',
  },
  ask: { en: 'Ask (Ctrl+Enter)', ru: 'Спросить (Ctrl+Enter)' },
  thinking: { en: 'Thinking…', ru: 'Думаю…' },
  askNew: { en: '＋ New question', ru: '＋ Новый вопрос' },
  newQuestion: { en: 'New question', ru: 'Новый вопрос' },
  deleteQa: { en: '🗑 Delete', ru: '🗑 Удалить' },
  noAskHistory: { en: 'No questions yet — ask one above.', ru: 'Пока нет вопросов — задайте выше.' },
  addTopicTitle: { en: 'Add a new topic', ru: 'Добавить новую тему' },
  addTopicDesc: {
    en: 'Paste an interview question. The selected AI will generate a full bilingual topic plugin (explanation, examples, visualizer, missions) under topics/.',
    ru: 'Вставьте вопрос с собеседования. Выбранная нейросеть сгенерирует полноценную двуязычную тему (объяснение, примеры, визуализатор, миссии) в папке topics/.',
  },
  addTopicPlaceholder: {
    en: 'e.g. What is the difference between ArrayList and LinkedList?',
    ru: 'например: В чём разница между ArrayList и LinkedList?',
  },
  generate: { en: 'Generate topic', ru: 'Сгенерировать тему' },
  selfGapsTitle: { en: 'Before the answer is written', ru: 'Перед тем как писать ответ' },
  selfGapsChecking: {
    en: 'Checking which facts this answer needs and your profile lacks… About a minute.',
    ru: 'Проверяю, каких фактов для этого ответа не хватает в профиле… Около минуты.',
  },
  selfGapsIntro: {
    en: 'The profile does not say these things. Answer what you can: an empty field is asked again next time, "I don\'t know" is not. The topic is written either way, and what stays unknown is said honestly in the answer, never made up.',
    ru: 'Этого в профиле нет. Ответьте на что можете: пустое поле спросят снова в следующий раз, «Не знаю» — нет. Тема будет создана в любом случае, а неизвестное в ответе будет названо честно и не будет выдумано.',
  },
  selfGapsRequired: { en: 'needed', ru: 'нужно' },
  selfGapsOptional: { en: 'nice to have', ru: 'желательно' },
  selfGapsSuggestion: { en: 'Likely:', ru: 'Вероятно:' },
  selfGapsBasis: { en: 'Based on:', ru: 'Основание:' },
  selfGapsUse: { en: 'Use as my answer', ru: 'Взять как мой ответ' },
  selfGapsAnswerPh: { en: 'Your answer, in any language', ru: 'Ваш ответ, на любом языке' },
  selfGapsApprox: { en: 'approximate, from memory', ru: 'примерно, по памяти' },
  selfGapsUnknown: { en: "I don't know", ru: 'Не знаю' },
  selfGapsUnreadable: {
    en: 'The check did not return a list of gaps. You can still generate: if the profile lacks facts, no topic is written and the run lists them instead.',
    ru: 'Проверка не вернула список пробелов. Генерацию всё равно можно запустить: если в профиле не хватит фактов, тема не создастся, а запуск перечислит, чего не хватает.',
  },
  selfGapsGenerate: { en: 'Generate with these answers', ru: 'Сгенерировать с этими ответами' },
  selfGapsAnyway: { en: 'Generate anyway', ru: 'Всё равно сгенерировать' },
  selfGapsStored: {
    en: 'Questions from the check of {date}, saved: no tokens spent this time.',
    ru: 'Вопросы из проверки от {date}, сохранённые: токены в этот раз не потрачены.',
  },
  selfGapsStale: {
    en: 'Questions from the check of {date}: your profile has changed since, so some may already be answered there. Check again to be sure.',
    ru: 'Вопросы из проверки от {date}: профиль с тех пор изменился, на часть из них он, возможно, уже отвечает. Проверьте заново, чтобы знать наверняка.',
  },
  selfGapsRecheck: { en: '↻ Check again', ru: '↻ Проверить заново' },
  selfGapsNone: {
    en: 'Nothing left to ask from that check.',
    ru: 'По той проверке спрашивать больше нечего.',
  },
  fitTitle: { en: 'Company fit', ru: 'Подхожу ли я компании' },
  fitWaiting: { en: 'cases to discuss', ru: 'кейсов ждут обсуждения' },
  fitOpen: { en: '🤝 Discuss and rebuild', ru: '🤝 Обсудить и пересобрать' },
  fitOpenHint: {
    en: 'Open the discussions this lesson was built from: continue any of them, then rebuild the lesson.',
    ru: 'Открыть обсуждения, из которых собран этот урок: продолжить любое и пересобрать урок.',
  },
  fitEmpty: {
    en: 'No cases yet. In the Job Search App run the deep research of a company on a vacancy, then press "Fit lesson in Dungeon".',
    ru: 'Кейсов пока нет. В Job Search App запустите глубокое изучение компании на вакансии и нажмите «Урок о соответствии в Dungeon».',
  },
  fitBack: { en: 'All cases', ru: 'Все кейсы' },
  fitCaseMeta: { en: '{settled} of {total} settled', ru: 'решено {settled} из {total}' },
  fitHasLesson: { en: 'lesson ready', ru: 'урок готов' },
  fitMapping: {
    en: "The assistant is going through the company's problems and your profile. About two minutes.",
    ru: 'Ассистент сопоставляет проблемы компании с вашим профилем. Около двух минут.',
  },
  fitMappingFailed: { en: 'The first pass failed.', ru: 'Первый проход не удался.' },
  fitMapAgain: { en: 'Run it again', ru: 'Запустить снова' },
  fitNoThread: { en: 'No discussion yet.', ru: 'Обсуждения пока нет.' },
  fitThinking: { en: 'The assistant is writing…', ru: 'Ассистент пишет…' },
  fitKindRole: { en: 'task of the role', ru: 'задача роли' },
  fitKindCompany: { en: 'company problem', ru: 'проблема компании' },
  fitStated: { en: 'stated', ru: 'заявлено' },
  fitInferred: { en: 'inferred', ru: 'выведено' },
  fitEvidence: { en: 'Evidence:', ru: 'На чём основано:' },
  fitVerdict_STRONG: { en: 'strong match', ru: 'сильное совпадение' },
  fitVerdict_PARTIAL: { en: 'partial', ru: 'частичное' },
  fitVerdict_NONE: { en: 'no match found', ru: 'совпадения нет' },
  fitStatus_OPEN: { en: 'In discussion', ru: 'Обсуждается' },
  fitStatus_PROPOSED: { en: 'A story is proposed: accept it or keep discussing', ru: 'Предложена история: примите её или продолжайте обсуждение' },
  fitStatus_ACCEPTED: { en: 'Story accepted', ru: 'История принята' },
  fitStatus_NO_MATCH: { en: 'No matching experience', ru: 'Подходящего опыта нет' },
  fitStoryProposed: { en: 'Proposed story:', ru: 'Предложенная история:' },
  fitStoryAccepted: { en: 'Accepted story:', ru: 'Принятая история:' },
  fitStoryRefused: { en: 'Story not used:', ru: 'История не используется:' },
  fitInputPh: {
    en: 'Answer, add what you remember, or ask back: "would my work on … fit here?" (Ctrl+Enter to send)',
    ru: 'Ответьте, допишите, что вспомнили, или спросите в ответ: «а подойдёт ли моя работа над …?» (Ctrl+Enter — отправить)',
  },
  fitSend: { en: 'Send', ru: 'Отправить' },
  fitAccept: { en: '✅ Accept the story', ru: '✅ Принять историю' },
  fitAcceptHint: {
    en: 'The story goes into the lesson as agreed and is saved among your answers for other topics about you.',
    ru: 'История войдёт в урок как согласованная и сохранится среди ваших ответов для других тем о себе.',
  },
  fitNoMatch: { en: '∅ Nothing fits', ru: '∅ Ничего не подходит' },
  fitNoMatchHint: {
    en: 'The lesson will say honestly that this would be new for you, and how you would approach it.',
    ru: 'Урок честно скажет, что это для вас новое, и как вы бы к этому подошли.',
  },
  fitReopen: { en: 'Reopen', ru: 'Вернуть в обсуждение' },
  fitGenerate: { en: 'Generate the lesson', ru: 'Сгенерировать урок' },
  fitRebuild: { en: '♻ Rebuild the lesson', ru: '♻ Пересобрать урок' },
  fitGenerateOpenConfirm: {
    en: '{n} problem(s) are not settled yet. They will be written from the profile alone, without what you might still add. Generate anyway?',
    ru: 'Не решено проблем: {n}. Они будут написаны только по профилю, без того, что вы ещё могли бы добавить. Всё равно генерировать?',
  },
  fitBackToThreads: { en: 'Back to the discussions', ru: 'К обсуждениям' },
  fitDelete: { en: 'Delete the case', ru: 'Удалить кейс' },
  fitDeleteConfirm: {
    en: 'Delete this case with all its discussions? The lesson, if generated, stays.',
    ru: 'Удалить этот кейс со всеми обсуждениями? Урок, если он сгенерирован, останется.',
  },
  rebuildTopic: { en: '♻ Rebuild from profile', ru: '♻ Пересобрать из профиля' },
  rebuildTopicTitle: { en: 'Rebuild the answer from the profile', ru: 'Пересобрать ответ из профиля' },
  rebuildTopicHint: {
    en: 'Write this answer again from the profile as it is now (new tasks, new answers). The current version stays until the new one is ready; the lesson is generated again, and the topic\'s progress (lesson, review, Boss Fight) starts over.',
    ru: 'Написать этот ответ заново по текущему профилю (новые задачи, новые ответы). Нынешняя версия остаётся, пока не готова новая; урок будет сгенерирован заново, а прогресс темы (урок, повторение, Boss Fight) начнётся с нуля.',
  },
  generating: { en: 'Generating…', ru: 'Генерация…' },
  reloadNew: { en: 'Reload to open new topic', ru: 'Перезагрузить, чтобы открыть тему' },
  genFinished: { en: '— topic generation finished —', ru: '— генерация темы завершена —' },
  aiNoteOpen: { en: 'Note for the AI', ru: 'Уточнение для ИИ' },
  aiNotePlaceholder: { en: 'Note for the AI (optional)', ru: 'Уточнение для ИИ (необязательно)' },
  aiNoteHint: {
    en: 'What you want from this run: a focus, what to keep short, a case to add. It goes at the end of the prompt.',
    ru: 'Что нужно от этой генерации: на чём сделать упор, что дать коротко, какой случай добавить. Добавляется в конец промпта.',
  },
  genStop: { en: 'Stop', ru: 'Остановить' },
  genStopping: { en: 'Stopping…', ru: 'Останавливаю…' },
  genStopHint: {
    en: 'Stop the AI run. What it has half-written is undone: a new topic is deleted, a lesson goes back to the previous one, code tasks are not added.',
    ru: 'Остановить работу ИИ. Недописанное откатывается: новая тема удаляется, урок возвращается к прежнему, задачи с кодом не добавляются.',
  },
  bossFight: { en: '⚔️ Boss Fight', ru: '⚔️ Битва с боссом' },
  bossFightTitle: { en: 'Boss Fight — ', ru: 'Битва с боссом — ' },
  bossFightAnswerPlaceholder: {
    en: 'Type your answer as if you were in the interview…',
    ru: 'Напишите ответ так, будто вы на собеседовании…',
  },
  submitAnswer: { en: 'Submit answer (Ctrl+Enter)', ru: 'Отправить ответ (Ctrl+Enter)' },
  evaluating: { en: 'Evaluating…', ru: 'Оцениваю…' },
  reEvaluate: { en: 'Try again', ru: 'Ответить заново' },
  examinerVerdict: { en: 'Examiner verdict', ru: 'Вердикт экзаменатора' },
  score: { en: 'Score', ru: 'Оценка' },
  notScored: { en: 'not answered yet', ru: 'ещё нет ответа' },
  passHint: {
    en: 'Score 6 or higher to unlock the next question.',
    ru: 'Наберите 6 или выше, чтобы открыть следующий вопрос.',
  },
  passed: { en: 'Passed', ru: 'Зачтено' },
  needMore: { en: 'Needs work — think again', ru: 'Недостаточно — подумайте ещё' },
  evaluateFailed: {
    en: "Couldn't grade your answer — the examiner returned no score. Please try again.",
    ru: 'Не удалось оценить ответ — экзаменатор не вернул оценку. Попробуйте ещё раз.',
  },
  topicCompleted: { en: '✅ Completed', ru: '✅ Пройдено' },
  catalogTitle: { en: 'Questions', ru: 'Вопросы' },
  theory: { en: 'Theory', ru: 'Теория' },
  files: { en: 'Files', ru: 'Файлы' },
  selectQuestion: {
    en: 'Pick a question from the tree on the left.',
    ru: 'Выберите вопрос в дереве слева.',
  },
  noTheoryYet: {
    en: 'No theory for this question yet.',
    ru: 'Для этого вопроса пока нет теории.',
  },
  generateTheory: { en: '✨ Generate theory', ru: '✨ Сгенерировать теорию' },
  goToPractice: { en: 'Go to practice →', ru: 'Перейти к практике →' },
  backToCatalog: { en: '← Catalog', ru: '← Каталог' },
  openingTheory: { en: 'Opening…', ru: 'Открываю…' },
  congratsTitle: { en: '🎉 Topic completed!', ru: '🎉 Тема пройдена!' },
  congratsBody: {
    en: 'You passed every boss-fight question for this topic. Well done!',
    ru: 'Вы зачли все вопросы Битвы с боссом по этой теме. Отличная работа!',
  },
  celebrateClose: { en: 'Nice!', ru: 'Класс!' },
  usageSession: { en: 'Session', ru: 'Сессия' },
  usageWeekly: { en: 'Week', ru: 'Неделя' },
  usageResets: { en: 'resets in', ru: 'сброс через' },
  aiProvider: { en: 'AI provider', ru: 'Нейросеть' },
  aiProviderShort: { en: 'AI', ru: 'ИИ' },
  missing: { en: 'missing', ru: 'нет' },
  installCli: { en: 'Install CLI', ru: 'Скачать CLI' },
  analyze: { en: '🔎 Analyze', ru: '🔎 Проанализировать' },
  analyzing: { en: 'Analyzing…', ru: 'Анализ…' },
  classDiagram: { en: 'Class diagram', ru: 'Диаграмма классов' },
  analyzeHint: {
    en: 'Create your classes, then click Analyze to see the class diagram.',
    ru: 'Создайте классы, затем нажмите «Проанализировать», чтобы увидеть диаграмму классов.',
  },
  noActiveFile: { en: 'Select or create a file on the left.', ru: 'Выберите или создайте файл слева.' },
  newFile: { en: 'New file', ru: 'Новый файл' },
  newFileName: { en: 'NewClass.java', ru: 'NewClass.java' },
  noFiles: { en: 'No files yet — create one above.', ru: 'Файлов пока нет — создайте выше.' },
  rename: { en: 'Rename', ru: 'Переименовать' },
  deleteFile: { en: 'Delete', ru: 'Удалить' },
  runQuery: { en: '▶ Run query', ru: '▶ Выполнить запрос' },
  schema: { en: 'Schema', ru: 'Схема' },
  runQueryHint: {
    en: 'Write a query and click Run to see the result.',
    ru: 'Напишите запрос и нажмите «Выполнить», чтобы увидеть результат.',
  },
  noResult: { en: 'Query ran — no rows.', ru: 'Запрос выполнен — строк нет.' },
  rows: { en: 'row(s)', ru: 'строк(и)' },
  runTests: { en: '▶ Run tests', ru: '▶ Запустить тесты' },
  testsHint: {
    en: 'Implement the method and click Run tests.',
    ru: 'Реализуйте метод и нажмите «Запустить тесты».',
  },
  expected: { en: 'expected', ru: 'ожидалось' },
  actual: { en: 'got', ru: 'получено' },
  style: { en: 'Style', ru: 'Стиль' },
  styleCustom: { en: '✏️ Custom…', ru: '✏️ Свой…' },
  stylePlaceholder: {
    en: 'describe a theme, e.g. cooking, Star Wars, chess…',
    ru: 'опиши тему, напр. кулинария, Star Wars, шахматы…',
  },
  styleName: { en: 'Save as…', ru: 'Название…' },
  save: { en: 'Save', ru: 'Сохранить' },
  version: { en: 'Version', ru: 'Версия' },
  generateVersion: { en: '✨ New version', ru: '✨ Новая версия' },
  addQuestion: { en: 'Add question', ru: 'Добавить вопрос' },
  addQuestionTitle: { en: 'Add a question', ru: 'Добавить вопрос' },
  addQuestionDesc: {
    en: 'Type an interview question. The AI picks its category (or creates a new one) and difficulty.',
    ru: 'Введите вопрос с собеседования. ИИ выберет категорию (или создаст новую) и сложность.',
  },
  addQuestionPlaceholder: {
    en: 'e.g. What is the difference between a process and a thread?',
    ru: 'например: В чём разница между процессом и потоком?',
  },
  addQuestionConfirm: { en: 'Add', ru: 'Добавить' },
  classifying: { en: 'Classifying…', ru: 'Классификация…' },
  // --- "Learn by micro-actions" lesson mode ---
  lesson: { en: 'Lesson', ru: 'Урок' },
  reference: { en: '📖 Reference', ru: '📖 Справочник' },
  backToLesson: { en: '← Back to lesson', ru: '← К уроку' },
  taskPhase: { en: 'Code task', ru: 'Задача' },
  finalTaskPhase: { en: 'Final task', ru: 'Итоговая задача' },
  taskOnPc: {
    en: 'This code task is solved on the PC: running code is off on the phone. Continue the lesson; the topic closes once the task is solved.',
    ru: 'Эта задача решается на ПК: запуск кода на телефоне выключен. Продолжай урок; тема закроется, когда задача будет решена.',
  },
  taskSolved: { en: '✓ This code task is solved.', ru: '✓ Эта задача решена.' },
  tasksGenerateHint: {
    en: 'The AI writes practice tasks that combine ideas of this topic and, if the topic has none yet, one final task on the whole topic. Only tasks whose reference passes its own tests are kept; existing tasks stay.',
    ru: 'ИИ напишет задачи, которые сочетают идеи темы, и, если её ещё нет, одну итоговую задачу на всю тему. Останутся только задачи, чей эталон проходит собственные тесты; существующие задачи не меняются.',
  },
  tasksNone: { en: 'The AI decided this topic needs no code tasks:', ru: 'ИИ решил, что задачи с кодом этой теме не нужны:' },
  tasksCommentPlaceholder: {
    en: 'Optional: what a task should be about',
    ru: 'Необязательно: о чём должна быть задача',
  },
  generateTasks: { en: '✨ Generate tasks', ru: '✨ Сгенерировать задачи' },
  generateMoreTasks: { en: '✨ More tasks', ru: '✨ Ещё задачи' },
  lessonGenResult: { en: 'Lesson generation:', ru: 'Генерация урока:' },
  lessonDoneTasksLeft: {
    en: 'Lesson completed. To close the topic, solve its code tasks: {n} left in the chain (⌨, on the PC).',
    ru: 'Урок пройден. Чтобы закрыть тему, реши её задачи с кодом: осталось {n} в цепочке (⌨, на ПК).',
  },
  taskHint: { en: 'Fix the code and click Run tests.', ru: 'Исправьте код и нажмите «Запустить тесты».' },
  caseNotRun: { en: 'not run: the program stopped first', ru: 'не запущен: программа остановилась раньше' },
  programOutput: { en: 'Program output', ru: 'Вывод программы' },
  hint: { en: 'Hint', ru: 'Подсказка' },
  showReference: { en: 'Show the reference solution', ru: 'Показать эталон' },
  debrief: { en: 'Debrief', ru: 'Разбор' },
  referenceSolution: { en: 'Reference solution', ru: 'Эталонное решение' },
  generateLesson: { en: '✨ Generate lesson', ru: '✨ Сгенерировать урок' },
  regenerateLesson: { en: '↻ Regenerate lesson', ru: '↻ Перегенерировать урок' },
  regenerateLessonWarning: {
    en: 'Regenerating replaces all exercises and resets lesson progress (Boss Fight progress is kept). Continue?',
    ru: 'Перегенерация заменит все упражнения и сбросит прогресс урока (прогресс Битвы с боссом сохранится). Продолжить?',
  },
  regenerateTitle: { en: 'Regenerate lesson', ru: 'Перегенерировать урок' },
  regenerateFullMode: {
    en: 'Full regeneration (otherwise: augment the existing lesson)',
    ru: 'Полная перегенерация (иначе — дополнить текущий урок)',
  },
  regenerateFullWarning: {
    en: 'Full regeneration replaces all exercises and resets lesson progress (Boss Fight progress is kept).',
    ru: 'Полная перегенерация заменит все упражнения и сбросит прогресс урока (прогресс Битвы с боссом сохранится).',
  },
  regenerateAugmentHint: {
    en: 'Augment keeps the current lesson and adds new atoms/exercises to it.',
    ru: 'Дополнение сохраняет текущий урок и добавляет к нему новые атомы и упражнения.',
  },
  regenerateCommentAugmentLabel: { en: 'What to add (required)', ru: 'Чем дополнить (обязательно)' },
  regenerateCommentFullLabel: {
    en: 'What must be in the atoms (optional)',
    ru: 'Что точно должно быть в атомах (необязательно)',
  },
  regenerateCommentFullHint: {
    en: 'This is an extra requirement — things the lesson must cover — not the basis for the whole lesson.',
    ru: 'Это дополнительное требование — что урок обязан покрыть, — а не основа всего урока.',
  },
  regenerateCommentAugmentPlaceholder: {
    en: 'e.g. add a section on collision handling and load factor',
    ru: 'напр. добавить раздел про коллизии и коэффициент загрузки',
  },
  regenerateCommentFullPlaceholder: {
    en: 'e.g. must include a comparison with TreeMap',
    ru: 'напр. обязательно включить сравнение с TreeMap',
  },
  regenerateConfirm: { en: 'Regenerate', ru: 'Перегенерировать' },
  generatingLesson: { en: 'Generating lesson…', ru: 'Генерация урока…' },
  lessonGenHint: {
    en: 'Turn this theory into a micro-actions lesson: short exercises instead of a wall of text.',
    ru: 'Превратите эту теорию в урок из микродействий: короткие упражнения вместо стены текста.',
  },
  check: { en: 'Check', ru: 'Проверить' },
  continueBtn: { en: 'Continue', ru: 'Продолжить' },
  backBtn: { en: '← Back', ru: '← Назад' },
  correct: { en: 'Correct!', ru: 'Верно!' },
  incorrect: { en: 'Not quite', ru: 'Не совсем' },
  unitLocked: { en: 'Complete the previous steps first', ru: 'Сначала пройдите предыдущие шаги' },
  discoveryPhase: { en: 'Discovery', ru: 'Открытие' },
  practicePhase: { en: 'Practice', ru: 'Практика' },
  capstonePhase: { en: 'Synthesis', ru: 'Синтез' },
  bossPhase: { en: 'Boss Fight', ru: 'Битва с боссом' },
  mistakesTitle: { en: 'Fix your mistakes', ru: 'Работа над ошибками' },
  mistakesLeft: { en: 'left', ru: 'осталось' },
  noMistakes: { en: '✅ No mistakes — nicely done!', ru: '✅ Ошибок нет — отлично!' },
  lessonCompleted: { en: '🏆 Lesson completed!', ru: '🏆 Урок пройден!' },
  typeAnswerPlaceholder: { en: 'Type your answer…', ru: 'Введите ответ…' },
  wordBankHint: { en: 'Tap the words in the right order.', ru: 'Нажимайте слова в правильном порядке.' },
  sortStepsHint: {
    en: 'Put the steps in order — drag them or use the arrows.',
    ru: 'Расставьте шаги по порядку — перетаскиванием или стрелками.',
  },
  moveUp: { en: 'Move up', ru: 'Переместить вверх' },
  moveDown: { en: 'Move down', ru: 'Переместить вниз' },
  matchPairsHint: { en: 'Match each item on the left with one on the right.', ru: 'Соотнесите элементы слева с элементами справа.' },
  trueLabel: { en: 'True', ru: 'Верно' },
  falseLabel: { en: 'False', ru: 'Неверно' },
  yourAnswer: { en: 'Your answer', ru: 'Ваш ответ' },
  // --- Global review ---
  review: { en: '🔁 Review', ru: '🔁 Повторение' },
  reviewTitle: { en: 'Review', ru: 'Повторение' },
  reviewEmpty: {
    en: 'Nothing to review yet — every practice exercise you answer in a lesson lands here, even if you stop halfway through.',
    ru: 'Пока нечего повторять — сюда попадает каждое практическое упражнение, на которое вы ответили в уроке, даже если урок не пройден до конца.',
  },
  reviewFinished: { en: '🎉 Everything due is answered!', ru: '🎉 Всё, что было к повторению, пройдено!' },
  reviewProgress: { en: 'answered', ru: 'отвечено' },
  reviewRemaining: { en: 'left', ru: 'осталось' },
  reviewTopicsTitle: { en: 'Topics in review', ru: 'Топики для повторения' },
  reviewOther: { en: 'Other', ru: 'Другое' },
  treeModuleEmpty: { en: 'No topics yet', ru: 'Тем пока нет' },
  treeSearchPlaceholder: { en: 'Search questions', ru: 'Поиск по вопросам' },
  treeSearchNothing: { en: 'Nothing found', ru: 'Ничего не найдено' },
  companyFilterAll: { en: 'All companies', ru: 'Все компании' },
  companyFilterLabel: { en: 'Questions picked for a company', ru: 'Вопросы, подобранные для компании' },
  companyFilterInactive: { en: 'Not current', ru: 'Неактуальные' },
  companyFilterInactiveHint: {
    en: 'Also show companies whose vacancies are over (hired, declined, rejected, closed), greyed out, and grey the questions picked only for them',
    ru: 'Показывать и компании, чьи вакансии закончились (отказ, закрыта, приняли), серыми, и серым — вопросы, подобранные только для них',
  },
  companyFilterProgress: { en: '{0} of {1} done', ru: 'пройдено {0} из {1}' },
  companyTopicOpen: { en: 'About the company', ru: 'О компании' },
  cheatShort: { en: 'Cheat sheet', ru: 'Шпаргалка' },
  cheatOpen: { en: 'A two-minute cheat sheet of the topic', ru: 'Шпаргалка по теме на пару минут' },
  cheatClose: { en: 'Back to the topic', ru: 'Вернуться к теме' },
  cheatGenerate: { en: '⚡ Generate the cheat sheet', ru: '⚡ Сгенерировать шпаргалку' },
  cheatRegenerate: { en: '↻ Write the cheat sheet again', ru: '↻ Переписать шпаргалку' },
  cheatGenerateHint: {
    en: 'Definitions, mechanics, numbers and traps from the main theory, for 2-3 minutes of reading',
    ru: 'Определения, механика, числа и ловушки из основной теории, на 2–3 минуты чтения',
  },
  cheatFromLesson: {
    en: 'No cheat sheet yet: these are the lesson\'s summaries. Generate one for the numbers and traps.',
    ru: 'Шпаргалки пока нет: это выжимки из урока. Сгенерируйте её, чтобы были числа и ловушки.',
  },
  cheatFromSections: {
    en: 'The short answer and the key facts of the topic.',
    ru: 'Короткий ответ и ключевые факты темы.',
  },
  cheatStale: {
    en: 'The theory has changed since this cheat sheet was written.',
    ru: 'Теория изменилась после того, как писалась шпаргалка.',
  },
  cheatNone: { en: 'This topic has no cheat sheet yet.', ru: 'У этой темы пока нет шпаргалки.' },
  cheatOtherLanguage: { en: 'Shown in {0}: there is none in this language.', ru: 'Показана на языке «{0}»: на этом языке её нет.' },
  cheatReadingTime: { en: '≈ {0} min', ru: '≈ {0} мин' },
  cheatReadGroup: { en: 'Go over the cheat sheets of this group', ru: 'Повторить шпаргалки этой группы' },
  cheatReadCompany: { en: 'Go over', ru: 'Повторить' },
  cheatReadCompanyHint: {
    en: 'The cheat sheets of everything picked for this company, on one page',
    ru: 'Шпаргалки всего, что подобрано для этой компании, на одной странице',
  },
  cheatRunSummary: { en: '{0} topics · ≈ {1} min', ru: 'Тем: {0} · ≈ {1} мин' },
  cheatRunRead: { en: '{0} of {1} read', ru: 'прочитано {0} из {1}' },
  cheatRunLeft: { en: '≈ {0} min left', ru: 'осталось ≈ {0} мин' },
  cheatRunReset: { en: 'Start over', ru: 'Начать заново' },
  cheatRunEmpty: { en: 'No topics to go over here yet.', ru: 'Здесь пока нет тем для повторения.' },
  cheatOpenTopic: { en: 'Open the topic', ru: 'Открыть тему' },
  cheatLoadFailed: { en: 'Could not load the cheat sheet.', ru: 'Не удалось загрузить шпаргалку.' },
  cheatMarkRead: { en: '✓ Read', ru: '✓ Прочитано' },
  cheatMarkUnread: { en: 'Mark as unread', ru: 'Снять отметку' },
  vacancyLinksTitle: { en: 'Picked for', ru: 'Подобран для' },
  vacancyNotCurrent: { en: 'not current', ru: 'неактуальна' },
  entryStaleHint: {
    en: 'Picked only for vacancies that are no longer current',
    ru: 'Подобран только для неактуальных вакансий',
  },
  treeUnplaced: { en: 'Not placed yet', ru: 'Не разложено' },
  mapOpen: { en: 'Open the roadmap', ru: 'Открыть карту' },
  mapBackToQuestion: { en: 'Back to the last question', ru: 'Назад к последнему вопросу' },
  mapTitle: { en: 'Roadmap', ru: 'Карта' },
  mapContinue: { en: 'Continue', ru: 'Продолжить' },
  mapDone: { en: 'Done', ru: 'Пройден' },
  mapNext: { en: 'Next up', ru: 'Следующий' },
  mapTree: { en: 'Question tree', ru: 'Дерево вопросов' },
  mapFit: { en: 'Fit', ru: 'Вписать' },
  mapZoomIn: { en: 'Zoom in', ru: 'Крупнее' },
  mapZoomOut: { en: 'Zoom out', ru: 'Мельче' },
  mapClose: { en: 'Close', ru: 'Закрыть' },
  mapModuleProgress: { en: '{0} of {1} done, not counting ◇', ru: 'Пройдено {0} из {1}, без учёта ◇' },
  treeOptional: { en: 'Extra topic: asked rarely, fine to skip', ru: 'Дополнительная тема: спрашивают редко, можно пропустить' },
  reviewAllOff: { en: 'All topics are off — enable one on the left to review.', ru: 'Все темы выключены — включите тему слева, чтобы повторять.' },
  backHome: { en: '← Home', ru: '← На главную' },
  // --- Spaced repetition ---
  reviewCounts: { en: 'due · waiting · mastered', ru: 'к повторению · ждут · освоено' },
  reviewStep: { en: 'Step {0} of {1}', ru: 'Шаг {0} из {1}' },
  reviewLapsed: { en: '⏰ Overdue — answered late, it still counts as usual', ru: '⏰ Просрочено — ответ с опозданием засчитывается как обычно' },
  reviewNothingDue: {
    en: 'Nothing is due right now. Spaced repetition brings each exercise back on its own schedule — that wait is what moves it into long-term memory.',
    ru: 'Сейчас нечего повторять. Интервальные повторения возвращают каждый вопрос в свой срок — именно это ожидание и переводит его в долговременную память.',
  },
  reviewNextDue: { en: 'Next repetition in {0}', ru: 'Следующее повторение через {0}' },
  reviewMore: { en: 'Continue — {0} more due', ru: 'Продолжить — ещё {0}' },
  reviewAhead: {
    en: 'Practise this topic ahead of schedule (its schedule stays untouched)',
    ru: 'Повторить тему досрочно (расписание не изменится)',
  },
  reviewAheadBanner: {
    en: '▶ Practising ahead of schedule — answers here do not move the repetition schedule.',
    ru: '▶ Досрочная тренировка — ответы здесь не двигают расписание повторений.',
  },
  reviewAheadEmpty: {
    en: 'Nothing to practise ahead in this topic — everything it has is already due.',
    ru: 'В этой теме нечего повторять досрочно — всё, что в ней есть, уже наступило.',
  },
  reviewAheadDone: {
    en: '🎉 Ahead-of-schedule practice finished — the schedule is untouched.',
    ru: '🎉 Досрочная тренировка завершена — расписание не тронуто.',
  },
  reviewBackToDue: { en: '← Back to scheduled review', ru: '← Вернуться к расписанию' },
  durationSoon: { en: 'soon', ru: 'скоро' },
  unitDay: { en: 'd', ru: 'д' },
  unitHour: { en: 'h', ru: 'ч' },
  unitMinute: { en: 'm', ru: 'м' },
  // --- Settings / self-update ---
  settingsReviewTitle: { en: 'Spaced repetition', ru: 'Интервальные повторения' },
  settingsReviewReset: { en: '↺ Reset the repetition schedule', ru: '↺ Сбросить расписание повторений' },
  settingsReviewResetDesc: {
    en: 'Puts every pooled exercise — mastered ones included — back on the first rung, due now. Every scheduled repetition date is thrown away, so the spacing already earned is lost and the whole list comes back at once. There is no undo. To drill one topic without this, use ▶ in the review screen instead.',
    ru: 'Возвращает все упражнения — включая освоенные — на первую ступень со сроком «сейчас». Все назначенные даты повторений стираются: набранные интервалы теряются, и весь список возвращается разом. Отменить нельзя. Чтобы просто прогнать одну тему, используйте ▶ на экране повторения.',
  },
  settingsReviewResetConfirm: { en: 'Yes, throw the schedule away', ru: 'Да, стереть расписание' },
  settingsReviewResetDone: { en: 'Schedule reset.', ru: 'Расписание сброшено.' },
  settings: { en: 'Settings', ru: 'Настройки' },
  settingsTitle: { en: '⚙️ Settings', ru: '⚙️ Настройки' },
  settingsUpdate: { en: '⬇️ Update', ru: '⬇️ Обновить' },
  settingsUpdateDesc: {
    en: 'Pull the latest commits from GitHub, rebuild and restart.',
    ru: 'Подтянуть новые коммиты из GitHub, пересобрать и перезапустить.',
  },
  settingsRestart: { en: '↻ Restart', ru: '↻ Перезапустить' },
  settingsRestartDesc: {
    en: 'Rebuild from the current local files and restart.',
    ru: 'Пересобрать из текущих локальных файлов и перезапустить.',
  },
  settingsUpToDate: { en: 'Up to date', ru: 'Актуально' },
  settingsCommitsBehind: { en: 'new commit(s)', ru: 'нов. коммит(ов)' },
  settingsUnsupervised: {
    en: 'Update/restart is available only when the app is launched from its desktop icon.',
    ru: 'Обновление/перезапуск доступны только при запуске через ярлык на рабочем столе.',
  },
  settingsNoSource: {
    en: 'The source tree was not found next to the app, so it cannot rebuild here.',
    ru: 'Рядом с приложением нет исходников, пересборка на этой машине невозможна.',
  },
  settingsNoGit: {
    en: 'No git checkout with an upstream — pulling from GitHub is unavailable here.',
    ru: 'Нет git-репозитория с апстримом — обновление из GitHub недоступно.',
  },
  settingsRestarting: {
    en: 'Updating — the app is rebuilding and restarting. This can take a couple of minutes…',
    ru: 'Обновление — приложение пересобирается и перезапускается. Это может занять пару минут…',
  },
  settingsRestartTimeout: {
    en: "The app is taking longer than expected. It's usually still rebuilding — reload to check.",
    ru: 'Приложение отвечает дольше обычного. Обычно оно ещё пересобирается — обновите страницу для проверки.',
  },
  settingsReloadNow: { en: 'Reload now', ru: 'Обновить страницу' },

  // --- Offline (PWA) ---
  offlineTitle: { en: '📶 Offline', ru: '📶 Офлайн' },
  offlineHint: {
    en: 'No connection — answers are kept on the device and sent later.',
    ru: 'Нет связи — ответы сохраняются на устройстве и уйдут позже.',
  },
  offlinePendingHint: {
    en: 'Answers are waiting to be sent. Tap to send them now.',
    ru: 'Есть несохранённые на сервере ответы. Нажмите, чтобы отправить.',
  },
  offlineSyncing: { en: 'Sending…', ru: 'Отправка…' },
  offlineDownload: { en: '⬇️ Download this domain', ru: '⬇️ Скачать этот раздел' },
  offlineDownloadDesc: {
    en: 'Stores every topic of the open domain — theory, lessons, images — so they work with no connection.',
    ru: 'Сохраняет все темы открытого раздела — теорию, уроки, картинки — чтобы они работали без связи.',
  },
  offlineDownloading: { en: 'Downloading…', ru: 'Скачивание…' },
  offlineStored: { en: 'stored responses', ru: 'сохранённых ответов сервера' },
  offlineNothingStored: {
    en: 'Nothing downloaded yet.',
    ru: 'Пока ничего не скачано.',
  },
  offlineClear: { en: 'Clear', ru: 'Очистить' },
  offlineClearDesc: {
    en: 'Removes the downloaded copies (the app itself keeps working offline).',
    ru: 'Удаляет скачанные копии (само приложение продолжит открываться офлайн).',
  },
  offlinePending: { en: 'waiting to be sent', ru: 'ждут отправки' },
  offlineSyncNow: { en: '⟳ Send now', ru: '⟳ Отправить сейчас' },
  offlineUnsupported: {
    en: 'Offline storage needs the installed app (an https:// or localhost address).',
    ru: 'Офлайн-хранилище работает только в установленном приложении (адрес https:// или localhost).',
  },
  voiceStart: { en: 'Speak', ru: 'Голосом' },
  voiceStop: { en: 'Stop', ru: 'Стоп' },
  voiceTranscribing: { en: 'Transcribing…', ru: 'Распознаю…' },
  voiceHint: {
    en: 'Record your answer; pauses are fine. Press Stop when you are done, and the text goes into the answer box.',
    ru: 'Запиши ответ голосом, паузы не мешают. Нажми «Стоп», когда закончишь, и текст попадёт в поле ответа.',
  },
  voiceNeedsHttps: {
    en: 'The microphone works only over https (Tailscale) or on localhost.',
    ru: 'Микрофон работает только по https (Tailscale) или на localhost.',
  },
  voiceMicDenied: { en: 'No access to the microphone.', ru: 'Нет доступа к микрофону.' },
  voiceNothingHeard: { en: 'No speech was recognised.', ru: 'Речь не распознана.' },
  voiceFailed: { en: 'Voice input failed', ru: 'Голосовой ввод не сработал' },
  voiceTimedHint: {
    en: 'Say the whole answer in one go, as on a call: its length and pauses are measured. A new recording replaces the answer.',
    ru: 'Произнеси ответ целиком, как на звонке: длина и паузы измеряются. Новая запись заменяет ответ.',
  },
  spokenAnswerNote: {
    en: 'This answer is meant to be spoken. A typed one is graded on content only and gets at most 5/10.',
    ru: 'Этот ответ нужно произнести. Написанный оценивается только по содержанию и получает не больше 5/10.',
  },
  spokenRecorded: { en: 'Recorded', ru: 'Записано' },
  spokenStart: { en: 'before the first word', ru: 'до первого слова' },
  secondsShort: { en: 's', ru: 'с' },
  spokenLongPauses: { en: 'pauses of 3 s+', ru: 'пауз от 3 с' },
  spokenTypedNow: {
    en: 'The text has grown well past what was recorded, so it counts as typed: at most 5/10.',
    ru: 'Текст заметно длиннее записанного, поэтому считается написанным: не выше 5/10.',
  },
  offlineBossUnavailable: {
    en: 'Boss Fight grading needs a connection — the answer is checked by AI on the PC.',
    ru: 'Проверка Битвы с боссом требует связи — ответ оценивает ИИ на компьютере.',
  },
  bulkDialogTitleTheory: {
    en: 'Generate theory for all questions without it',
    ru: 'Сгенерировать теорию для всех вопросов без неё',
  },
  bulkDialogTitleAtoms: {
    en: 'Generate lessons for all topics without one',
    ru: 'Сгенерировать уроки для всех тем без них',
  },
  bulkDialogTitleTasks: {
    en: 'Generate code tasks for all Java topics with a lesson',
    ru: 'Сгенерировать задачи с кодом для всех Java-тем с уроком',
  },
  bulkDialogTitleCheats: {
    en: 'Generate cheat sheets for all topics without one',
    ru: 'Сгенерировать шпаргалки для всех тем без них',
  },
  bulkDialogCount: { en: 'Items to generate:', ru: 'Будет сгенерировано:' },
  bulkModules: { en: 'Modules', ru: 'Модули' },
  bulkCategories: { en: 'Categories', ru: 'Категории' },
  bulkAllGroups: { en: 'All', ru: 'Все' },
  bulkCompanies: { en: 'Companies', ru: 'Компании' },
  bulkCompaniesClear: { en: 'Clear', ru: 'Сбросить' },
  bulkCompaniesOff: {
    en: 'None ticked: every question of the ticked modules. Tick companies to take only what their vacancies picked.',
    ru: 'Ничего не отмечено: все вопросы отмеченных модулей. Отметьте компании, чтобы взять только выбранное для их вакансий.',
  },
  bulkCompaniesOn: {
    en: 'Only the questions the ticked companies\' vacancies picked, in the ticked modules.',
    ru: 'Только вопросы, выбранные для вакансий отмеченных компаний, в отмеченных модулях.',
  },
  bulkEndTime: { en: 'Stop by', ru: 'Остановить к' },
  bulkEndTimeHint: {
    en: 'A time already past today means tomorrow (e.g. 10:00 tonight = tomorrow morning).',
    ru: 'Время, уже прошедшее сегодня, означает завтра (например, 10:00 ночью = завтра утром).',
  },
  bulkMaxPercent: { en: 'Max usage by that time', ru: 'Максимум расхода к этому времени' },
  bulkMaxPercentHint: {
    en: 'While the 5-hour limit window resets before the stop time, up to 100% may be used; '
      + 'after the last reset the loop keeps usage under this cap so you are not locked out.',
    ru: 'Пока 5-часовое окно лимитов сбрасывается до времени остановки, можно тратить до 100%; '
      + 'после последнего сброса цикл держит расход ниже этого порога, чтобы не заблокировать вас.',
  },
  bulkMaxWeeklyPercent: {
    en: 'Max usage of the weekly limit',
    ru: 'Максимум расхода недельного лимита',
  },
  bulkMaxWeeklyPercentHint: {
    en: 'The weekly window resets in days, so hitting this cap ends the run instead of '
      + 'pausing it — raise it and start again if you want to keep going.',
    ru: 'Недельное окно сбрасывается через несколько дней, поэтому при достижении этого '
      + 'порога цикл завершается, а не ждёт — поднимите порог и запустите заново, если нужно продолжить.',
  },
  bulkNoDeadline: {
    en: 'No stop time — run until the topics run out or I stop it',
    ru: 'Без времени остановки — работать, пока не закончатся темы или я не остановлю',
  },
  bulkNoDeadlineHint: {
    en: 'For daytime runs: the loop keeps every 5-hour window under the cap below, '
      + 'so the rest stays available for your own work. When the cap is hit it pauses '
      + 'until the window resets and then continues.',
    ru: 'Для запуска днём: цикл держит каждое 5-часовое окно ниже указанного порога, '
      + 'так что остальное остаётся для вашей работы. При достижении порога он ждёт '
      + 'сброса окна и продолжает.',
  },
  bulkMaxPercentWindow: {
    en: 'Max usage per 5-hour window',
    ru: 'Максимум расхода за 5-часовое окно',
  },
  bulkMaxPercentWindowHint: {
    en: 'The reading covers all Claude usage, including your own parallel work, '
      + 'so the loop backs off on its own while you are busy.',
    ru: 'Показатель учитывает весь расход Claude, включая вашу параллельную работу, '
      + 'так что цикл сам притормаживает, пока вы заняты.',
  },
  bulkStart: { en: 'Start', ru: 'Начать' },
  bulkStop: { en: 'Stop', ru: 'Остановить' },
  bulkStopping: { en: 'Stopping…', ru: 'Останавливается…' },
  bulkDismiss: { en: 'Hide', ru: 'Скрыть' },
  bulkUntil: { en: 'until', ru: 'до' },
  bulkPhaseGenerating: { en: 'Generating', ru: 'Генерация' },
  bulkPhaseWaitingPace: { en: 'Waiting (request spacing)', ru: 'Ожидание (пауза между запросами)' },
  bulkPhaseWaitingUsage: { en: 'Waiting for usage data', ru: 'Ожидание данных о лимитах' },
  bulkPhaseWaitingReset: { en: 'Paused until the limit resets', ru: 'Пауза до сброса лимита' },
  bulkPhaseFinished: { en: 'Done', ru: 'Готово' },
  bulkPhaseStopped: { en: 'Stopped', ru: 'Остановлено' },
  bulkPhaseEndReached: { en: 'Stop time reached', ru: 'Достигнуто время остановки' },
  bulkPhaseCapReached: { en: 'Usage cap reached', ru: 'Достигнут порог расхода' },
  bulkPhaseWeeklyCapReached: {
    en: 'Weekly usage cap reached',
    ru: 'Достигнут недельный порог расхода',
  },
  bulkWeekly: { en: 'week', ru: 'нед.' },
  bulkPhaseNoResetInfo: {
    en: 'Stopped: no limit-reset info',
    ru: 'Остановлено: нет данных о сбросе лимитов',
  },
};

/**
 * A chrome string. Falls back to another translated language rather than
 * rendering "undefined" when a UI language has no entry for the key.
 */
export function ui(key: keyof typeof UI | string, lang: Lang): string {
  const entry = UI[key];
  if (!entry) return key;
  return entry[lang] ?? entry[FALLBACK_LANG] ?? tl(entry, lang) ?? key;
}

/** Fills {0}, {1}, … in a UI pattern. */
function fmt(pattern: string, ...args: (string | number)[]): string {
  return pattern.replace(/\{(\d+)\}/g, (m, i) => String(args[Number(i)] ?? m));
}

/** A chrome string in every UI language, for places that need a Localized value. */
export function uiAll(key: string): Localized {
  return LANG_CODES.reduce<Localized>((acc, code) => ({ ...acc, [code]: ui(key, code) }), {});
}

/** A chrome string with {0}, {1}, … placeholders filled in. */
export function fmtUi(key: string, lang: Lang, ...args: (string | number)[]): string {
  return fmt(ui(key, lang), ...args);
}

export function stepLabel(lang: Lang, current: number, total: number): string {
  return fmt(ui('stepPattern', lang), current, total);
}

export function questionLabel(lang: Lang, current: number, total: number): string {
  return fmt(ui('questionPattern', lang), current, total);
}

export function statusLabel(lang: Lang, status: string): string {
  const key = `status_${status}`;
  return UI[key] ? ui(key, lang) : status;
}
