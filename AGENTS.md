# AGENTS.md

Instructions for AI coding agents working in this repository.

## Project Snapshot

This is a local interactive Java interview-prep app ("Java Interview Dungeon").
It turns interview questions into self-contained learning topics with theory,
practice, missions, visualizations, SQL exercises, coding challenges, a
Duolingo-style micro-actions lesson mode, and Claude Code assistance.

The architecture is intentionally split:

- `backend/`: Spring Boot API on Java 21. It serves topics, runs Java snippets in
  a child JVM, analyzes structural topics, runs SQL exercises in disposable H2
  databases, tracks progress in PostgreSQL, serves and generates micro-action
  lessons, and calls the Claude Code CLI.
- `frontend/`: React 18 + TypeScript + Vite app. It uses Zustand stores, Monaco,
  Mermaid, and topic visualizers imported dynamically from `topics/*`.
- `visual-runtime/`: dependency-free Java library placed on the classpath of
  learner code. It emits `@@TRACE@@{json}` events for the frontend to replay.
- `topics/<id>/`: content plugins. A topic folder defines metadata, explanations,
  starter/example code, missions, boss-fight questions, an optional
  `learning-atoms.json` micro-lesson, and sometimes a visualizer.
- `topics-private/<id>/`: the same, for the private `me` domain; git-ignored.
- `prompts/`: strict contracts for generated topics. Treat these as source of
  truth when adding or repairing topics.

This is a local personal tool. The Java runner has a timeout and heap cap, but it
is not a production-grade sandbox.

### Domains (subject areas)

The app is multi-domain: a "domain" is a subject area above categories, and the
home screen shows one domain at a time. Current domains: `java` (the original
interview prep, with the static question catalog), `ndm` (the IT8516
"Network Design and Management" university course, imported as theory topics),
`qa` (QA interview prep, theory topics parsed from the user's question
base; ids prefixed `qa-`), and the two private ones: `me` (questions about the
candidate; see The private `me` domain below) and `company` (what to know about
an employer before an interview; see The private `company` domain).

- A topic declares its domain via `domainId` in `topic.yaml`. An absent
  `domainId` means `java`, so all legacy topics are unaffected.
- The domain list lives in `frontend/src/domains.ts` (id, bilingual title,
  icon); the active domain is persisted by
  `frontend/src/engine/domainStore.ts` (localStorage, like the language).
- The header renders domain-switcher pills; the app title is the active
  domain's title. A deep link to a topic of another domain (`#/q/ndm-...`)
  auto-switches the domain.
- Only the `java` domain has the static `CATALOG` and the "Add question"
  button; other domains build their category tree purely from their topics'
  `categoryId`/`categoryName`. Manual questions carry a `domainId` (`java`
  default, or `me`) and an optional `note`: the Job Search App puts the
  about-me questions it expects at an interview into the `me` tree with that
  interview as the note — followed by the written answers the candidate
  submitted in that vacancy's application form, so the lesson shows what was
  sent (hence `MAX_NOTE` 12000, not a one-liner's 2000) — (`POST
  /api/questions`, `domainId: me`), and their
  topics are generated here — the gaps step is why. A `me` question is
  classified into the five `me-*` categories, its English text is kept as
  given (asked in English; the other languages only label the tree), one
  question per text (adding it again returns the same id), and the note
  pre-fills "Note for the AI". The topic generated for it gets `catalogId:
  manual-N` stamped into topic.yaml by `SelfTopicGenerator` (not asked of the
  AI; a rebuild keeps it): that link is how the tree attaches the topic to the
  question and how the Job Search App sees *topic ready*. The `java` tree is additionally
  arranged into roadmap stages and modules (see Frontend Notes).
- "Add topic" works in every domain: the request carries `domainId`, and
  `TopicPromptBuilder.appendDomain` adds a block that overrides the Java-shaped
  `prompts/add-topic.md` — it sets `domainId`, requires the `<domain>-` id
  prefix, forces `mode: theory`, suppresses the Java category/mode heuristics,
  and lists the categories that domain already uses. Cross-link context is
  filtered to the same domain, and the generation task is keyed
  `add-topic:<domainId>` so two domains cannot attach to each other's run.
- Progress tables still key by `topic_id` only — topic ids are a single global
  namespace, so new domains use an id prefix (e.g. `ndm-`) by convention.
- The global review pool is filtered to the active domain on the frontend; the
  backend review endpoints stay domain-agnostic.
- Non-programming domains use `mode: theory` topics (explanation + Boss Fight);
  their explanations may embed images from `topics/<id>/images/`, served by
  `GET /api/topics/{id}/assets/**`.

### The private `company` domain

`company` ("Companies") holds one topic per employer the user is about to
interview with: what the company does, for whom, how it earns, its facts, and a
one-minute answer to "What do you know about us?". Private for the same reason
as `me`, and through the same mechanism (the `topics-private/` root,
`PrivateDomains`): which companies the user interviews with must not reach the
public repository.

- Generation is the `company` package (`company/CompanyTopicGenerator`, key
  `add-topic:company`), entered from the ordinary `POST /api/topics/generate`
  when `domainId` is `company`: `question` is the company's NAME and `note` is a
  BRIEF about it. The Job Search App writes that brief from the company's own
  website and orders the topic; the "Add topic" dialog works too if a brief is
  pasted as the note. Without a name, with a brief under
  `MIN_BRIEF_CHARS`, or for a company that already has a topic, the endpoint
  answers 409 with `{"error": ...}`. "Already has a topic" compares
  `CompanyTopicGenerator.companyKey` (case, punctuation and legal forms
  dropped) with each topic's title and id slug, since the AI titles the topic
  itself. A private domain has ONE generation key, so while its run is going
  a second order (here, in `me` and in the gaps step) is refused with 409 too,
  instead of silently joining the run of another question and dropping its
  note and answers; order again once `/generate/active` no longer lists it.
- The **company filter** of the question tree (`shell/CategoryTree`, any
  domain) shows only the questions the Job Search App's picker chose for one
  employer. That app owns the data and sends ALL its vacancies on every sync,
  `PUT /api/vacancies` (`vacancies/VacancySnapshot.clean`, the only check;
  `VacancyRepository.replaceAll`), after a pick and every ten minutes: id,
  company, title, `active` (false once hired/declined/rejected/closed) and the
  picked `ref`s (a topic id or `manual-N`; an entry matches by either, so a
  question that got its topic since still matches) with the picker's `reason`
  and, for an about-me question, that vacancy's `note`. Kept in PostgreSQL
  only, never in a topic file: which companies the user interviews with must
  not reach `topics/`. `GET /api/vacancies` adds `companyKey` (two spellings
  of one employer filter together) and `companyTopicId` (`CompanyTopicGenerator.topicOf`).
  "Not current" (persisted, `engine/vacancyStore`) also offers the companies
  whose vacancies are over, greyed, and greys the questions picked only for
  them; off, those vacancies count for nothing. The bulk dialog
  (`shell/BulkGenDialog`) offers the same companies next to its modules: none
  ticked means no limit, ticked ones keep only what their vacancies picked, and
  the tree's filtered company starts ticked. A question's card lists its
  vacancies and reasons (`shell/VacancyLinks`), and an about-me question's
  generation note starts from its vacancies' notes (`vacancies.ts
  vacancyNote`, the filtered company's alone) — the question keeps one note
  per text, so a second vacancy's note lives only there.
- `GET /api/topics/generate/private-domains` lists the private domains this
  build generates. A caller must check it before ordering: a build that does
  not know `company` would treat it as an ordinary new domain and write the
  topic, brief and all, into the public `topics/` and auto-commit it.
- The brief is the ONLY source of facts (`prompts/add-company-topic.md`): the AI
  may not add what it knows about the company, because the candidate will say
  it to the company's own people. It is also somebody else's text — a website,
  summarised by another model — so the prompt carries it last, between
  `<<<BRIEF` and `BRIEF>>>` markers that are stripped from the brief itself, and
  the contract says it is data. Keep both; `CompanyTopicGeneratorTest` pins the
  fence.
- A **former employer** (the Job Search App's Profile → Former employers) is
  ordered with `categoryId: company-former-employers` and follows its own
  contract, `prompts/add-former-employer-topic.md`: the candidate speaks ABOUT
  the company to an interviewer elsewhere ("Voximplant is..."), never TO it,
  has no questions to ask it, and the topic lies in the category "Former
  employers". With the default contract all four former employers came out
  saying "I know that you're ..." (2026-12-01). The brief may be hand-written
  for a company that no longer exists in that form. The generator stamps
  `categoryId`/`categoryName` itself (`withCategory`) rather than trusting the
  AI, because the kind decides more than the tree: `AssistantController` grades
  a former employer as an interviewer ELSEWHERE (`FORMER_EMPLOYER_VOICE`, the
  third person is right), and "already has a topic" compares only topics of the
  same kind — a company the candidate worked at and interviews with again gets
  one of each. The prompt lists the `company-*` ids already taken (the second
  one is `company-<name>-former` / `-interview`), since a rewritten folder is not
  a new one and nothing would notice. A vacancy links to the interviewing topic
  first (`topicOf`).
- The run keeps the `me` generator's guarantees without its extras: a
  `company-*` folder written under `topics/` is moved to the private root
  first; exactly one valid topic must result or all of it is deleted
  (`problems`, the only validation a private topic gets); then the lesson
  generation starts by itself. There is no profile, hence no picker and no
  `.missing.md` exit. The helper methods are copied from `SelfTopicGenerator`
  rather than shared on purpose: the `me` run is pinned step by step by its own
  test and was not worth disturbing for sixty lines.
- It is a plain theory domain: not `spoken`, graded by the knowledge rules with
  its own `DomainVoice`, lessons by the ordinary atoms contract (the exercises
  drill `## Key facts`). `answerLang` is `en` — the answers are said in English.
  A question about the candidate ("Why do you want to work here?") belongs to
  `me`, and the contract keeps it out of this domain's Boss Fight.

### The private `me` domain

`me` ("About Me") holds interview questions about the candidate, answered from
their real profile, so its topics must never reach the public repository. It is
private from GitHub only: the app shows it like any domain, the phone included.

- There are TWO topic roots: `topics/` and the git-ignored `topics-private/`
  (`RepoPaths.topicRoots()`). Anything that reads or writes a topic by id goes
  through `RepoPaths.topicDir(id)`, which finds the root holding it (public
  first); `TopicRepository.listTopics()` merges both. `topicsDir()` is left for
  what is public by nature: where technical topics are CREATED. A new by-id
  call site written as `topicsDir().resolve(id)` silently breaks for every
  private topic and no test would notice — `TopicRootsTest` pins the lookup,
  not its callers.
- Privacy is decided by the ROOT a path is in, not by a topic's domain:
  `GitAutoCommit` drops every path under `privateTopicsDir()` (`isPrivate`),
  for the topic, its lesson and a translated version alike, and it does so
  without relying on `.gitignore` (`GitAutoCommitTest` runs with none).
  `topics/PrivateDomains` only says which domains must be created there, and
  `TopicContractTest` fails on a private-domain topic found under `topics/`.
- The contract tests walk `topics/` only, so a private topic is validated by
  nothing but `SelfTopicGenerator.problems` at creation. Keep that check; it is
  why a generated topic that breaks the shape is discarded, not kept.
- Generation is the `me` package (`me/SelfTopicGenerator`, key `add-topic:me`),
  entered from the ordinary `POST /api/topics/generate` when `domainId` is
  `me`. It does not use `prompts/add-topic.md` plus a DOMAIN block: it has its
  own contract, `prompts/add-self-topic.md`, and is a `startJob` because it
  must be able to end WITHOUT a topic. Steps: a read-only picker run sees the
  profile's outline (`ProfileSnapshot.outline`: headings only, plus one line of
  each work task's technologies, details in parentheses dropped and cut at
  `MAX_TECHNOLOGIES` — a heading says what was built, not in what, and a Python
  question once missed the one project whose heading did not say Python) and names the
  sections the question needs, only those go into the prompt (an unreadable
  picker answer sends everything); the AI writes `topics-private/<id>/`, or
  `topics-private/.missing.md` when the facts are not enough, and then the task
  ends as `error` carrying that list; a `me-*` folder written under `topics/`
  is moved to the private root before anything else; exactly one valid topic
  must result or all of it is deleted; then the lesson generation starts by
  itself. `SelfTopicGeneratorTest` pins each of these with a fake AI.
- That stop is what a generation ordered from OUTSIDE the app gets. In the app
  a `me` generation goes through the **gaps step** first (`SelfGapsDialog`,
  `POST /api/topics/generate/me/gaps`, synchronous, two read-only runs on the
  assistant model): `me/SelfGaps` asks which facts the answer needs and the
  profile lacks, each as a question, some with a `suggestion` — a likely answer
  the profile points to, never a number it does not contain, and dropped by the
  parser when it comes without a `basis`. The candidate answers what they can,
  marks what they do not know, and generates either way: the request then
  carries `proceed: true`, the prompt gets a PROCEED block, and the contract's
  "When the run carries a PROCEED block" switches the stop rule off while
  keeping "no invented facts" — the unknown is said plainly in the answer. A
  suggestion is used only when the candidate takes it over, and then as an
  approximate fact. Do not make the model fill gaps on its own: a made-up
  figure is rehearsed and then said to an interviewer.
- The answers live in `topics-private/.answers.json` (`me/SelfAnswers`, outside
  Git) and join every later generation as sections `A1…`: an answer, an
  approximate answer (said hedged), or "does not know" (never asked again; an
  empty field is not saved and is asked again). The gaps step hands the refs of
  the sections it read back to the generation (`profileRefs`), so the picker
  runs once.
- **Rebuild from profile** (`replaceTopicId` on the same request, the button
  on a `me` topic) writes an existing topic again under the same id. The
  current folder waits in `topics-private/.rebuild/<id>` and is put back on
  every way out that is not a valid topic of that id; a leftover of a killed
  run is restored by the next one. The old lesson goes with the old answer,
  and so does the topic's progress (`progress/TopicProgressReset`: live Boss
  Fight answers superseded, lesson answers, review schedule and completion
  deleted), inside the same try so a failed reset puts the old topic back: a
  boss question keeps its id when it keeps its wording, and an old pass would
  otherwise count against the new reference.
- `me` and `company` runs share the private root and may overlap, so each
  counts only the folders that can be its own
  (`PrivateDomains.mayBelongTo`: no dot-folder, nothing named for another
  private domain). Without it one run discarded the other's topic as "one too
  many" — or `.rebuild`, with the topic set aside in it.
- Each gaps check is stored in `topics-private/.gaps.json` (`me/SelfGapsCache`,
  per question + note + rebuilt topic + UI language), so closing the dialog
  without generating does not cost the two runs again: the next open shows the
  stored questions, minus those answered since. It remembers a hash of the
  profile it read; once the profile changes the questions are still shown, but
  marked stale, and "Check again" (`refresh: true`) runs a new check. A stale
  check hands back no section refs: they are positions ("W3" is the third
  task) and may name other sections now, so the generation picks again. An
  unreadable check is never stored.
- The answers file is never overwritten when it cannot be read: `save` sets
  it aside as `.answers.json.unreadable-<millis>` first. The gaps dialog sends
  `proceed` only when the gaps were actually found; after a failed check the
  `.missing.md` stop stays on.
- The profile is `me/ProfileSnapshot`: the folder `app.me.profile-dir`
  (`me.profile-dir` in `config/secret.yml`) with `candidate-profile.md`
  (required), `resume.md` and `screening-answers.md`, as the Job Search App
  exports them. It is read per generation and pasted into the prompt; the AI is
  never pointed at the folder, which lies outside its working directory.
  Without it the endpoint answers 409 with `{"error": ...}`, which
  `startGeneration` shows as the reason.
- A fourth, optional file, `work-tasks.md`: the candidate's real work tasks,
  described from their commits by the Job Search App, one `### <key> — <title>`
  section per task (refs `W1…`, most significant first). It is where the "how
  was it done" facts the stop test demands usually are. The tasks are a page
  each and there may be dozens, so they are never sent wholesale: the picker is
  told to choose only the ones the question is about, most needed first, and
  `SelfTopicPrompts.picked` keeps at most `MAX_WORK_TASKS` in the picker's order,
  never by significance (significance ranks a task in the career, not its use to
  the question: a Python question once lost the one small project that was all
  Python to six larger ones that touched it). A task whose key the question or its
  note names (`named`) takes the first places under that cap, whatever the picker
  said: the key as written ("PB-463", "stock-price-prediction-bot"), a key with a
  number as words ("PB 463"), or its words with generic last words like "bot"
  dropped and followed by such a word ("your stock price prediction project"); a
  one-word key never. Keys are often technology names, so plain words alone do
  not match: "spring-boot-app" must not answer every Spring Boot question. The
  "send everything" fallback of an unreadable picker answer means the profile
  WITHOUT them (`withoutWorkTasks`), plus only the named ones (`fallback`). Do
  not add the other W sections to that fallback — it is a few hundred
  kilobytes. `WorkTaskSectionsTest` pins all of this.
- A fifth, optional file, `employers.md`: the companies the candidate worked
  at, one `### <company>` section each (refs `E1…`), a brief the Job Search App
  researched from the company's own website (Profile → Former employers) — what
  the company does, its product, customers. Interviewers ask "what does
  <employer> do?" about the CV, and the profile only names the company. The
  picker is told to choose a company's section when the question names that
  employer or asks what it did; like W, E sections stay out of the "send
  everything" fallback (`ProfileSnapshot.isDetail`). A brief is another model's
  summary of a website, the same text the `company` generator fences, so both
  `me` prompts (topic and gaps, `SelfTopicPrompts.appendFacts`) put the E
  sections last, between `<<<EMPLOYERS` and `EMPLOYERS>>>` (stripped from the
  brief), as data that describes the company TODAY and never the candidate's
  work. `EmployerSectionsTest` pins it.
- Grading: a `DomainVoice` with `spoken` is graded by `api/SpokenAnswerGrading`
  instead of the knowledge rules. The reference is ONE explanation per topic,
  written around its main question, and handed over whole it turned into a
  checklist: a follow-up ("what if the webhook arrives twice?") was marked
  down for not naming the employer and the dates. So the grader is told the
  question's role — the first `bossFight` entry is the main question (model
  answers: the 30/90-second ones, 60-120 s), every other one a follow-up
  (model answer: its entry under the follow-up questions, 20-60 s, no
  context to add) — and only facts that answer THIS question are required;
  context nobody asked for goes in an unscored "Could add:" line. Do not make
  the key facts a checklist again. There is deliberately no reference-answer
  field in `quiz.yaml`. `EvaluationPromptTest` pins all of this.
- Delivery is measured, not guessed: in a `spoken` domain (`spoken: true` in
  `frontend/src/domains.ts`) `VoiceInputButton` asks `/api/voice/transcribe`
  for `timing`, and the worker returns when the first word began, the last
  ended and the silences of 1 s+ between words (`voice/SpeechTiming`, from
  Whisper's word timestamps, which faster-whisper maps back onto the original
  recording although VAD cut the silence out of the text). That travels as
  `delivery` in the evaluate request; the grader is given the length, the
  silence before the first word (5 s+ is a slow start) and the pauses of 3 s+.
  A recording REPLACES the answer instead of being inserted, or the time
  between takes would go unmeasured; the text may be corrected, but once it
  grows past 1.25x the recorded words (+5) it counts as typed. A typed answer
  is graded on content only and capped at `WRITTEN_SCORE_CAP` = 5, below the
  pass mark: the prompt says so and `BossQuestionForm` enforces it. Word
  timestamps cost the worker time, so other domains do not ask for them.
- `answerLang` in `frontend/src/domains.ts` is the language answers are SPOKEN
  in; `BossQuestionForm` passes it to `VoiceInputButton` as `speechLang`,
  because Whisper's model follows the language and an English answer under a
  Russian UI would go to the Russian model. The verdict stays in the UI
  language.
- Lessons: `AtomsPromptBuilder.SELF_DOMAIN` overrides the technical lesson
  contract for a `me` topic (5-8 atoms, facts instead of code, every practice
  prompt names its context). Lessons of this domain are checked by no test
  either.

### Company fit: a company's problems tied to the candidate's experience

A `me` topic of its own kind (`me-fit-<company>`, category `me-company-fit`):
for each main task and problem of ONE company, which piece of the candidate's
experience answers it and how to say so. It is the lesson the candidate rehearses
last before an interview there.

- **Where the problems come from.** The Job Search App's deep research of the
  company (a web agent's report: what the company does, its stack, its problems,
  the role's typical tasks, each claim `STATED` by a source or `INFERRED`). That
  app orders a **case** per vacancy: `POST /api/fit/cases` (`api/FitController`,
  `me/FitService.order`) with the research and the problems.
  `GET /api/fit/cases` is also how it learns that this build knows the feature
  (an older build answers 404). The research is another program's summary of web
  pages: bounded in `FitCases`, fenced (`<<<RESEARCH`) in every prompt, never a
  fact about the candidate.
- **A case** (`me/FitCases`, one JSON file in `topics-private/.fit/`) holds at
  most seven problems (`choose`: the role's tasks first, then the company's by
  weight) and a **thread** per problem. A new research keeps every thread the
  candidate worked on (`merge`); a problem id is never given twice.
- **The first pass** (`FitService.map`, background): the profile picker chooses
  sections for the whole case, then ONE strong read-only run
  (`AiTask.DISCUSS`: no files written, the generation model) answers for every
  problem a verdict (`STRONG`/`PARTIAL`/`NONE`), the story it proposes and the
  message that opens the thread: a proposal to confirm, or one concrete question.
  It may ask once for sections it has not seen (`need`).
- **The discussion** (`FitService.say` → `reply`, background, the problem is
  `pending` until the reply is there): one strong read-only run per message of
  the candidate, given the whole thread (history is resent, no CLI session), the
  problem, the chosen sections and the other problems' stories. The candidate may
  answer, bring what the profile lacks, or ask back ("would X fit?"). **The
  assistant can only propose** (`PROPOSED`, never without a story,
  `FitPrompts.parseReply`); the candidate settles a thread: *Accept* or *Nothing
  fits*, and may reopen it at any time, also after the lesson exists.
  The runs live on an in-process executor, so at startup `FitService` turns a
  `RUNNING` mapping into `FAILED` and clears every `pending`
  (`FitCases.recoverInterrupted`): a run of a gone JVM never finishes, and
  both flags lock the thread and the lesson until they are cleared.
- **The code of the candidate's tasks** is read by the first pass and the
  replies, so the assistant looks up how a system worked instead of asking.
  `work-tasks.md` lists under a task each repository it touched with the task's
  last commit there (`` - `<path>` @ <full hash> ``, written by the vault export
  from the Job Search App's `work_task_commit`). `me/TaskCode` takes that commit
  out of git (`git archive`; the path is often an archived repository's history
  with no working tree) into a temp folder, without files named like secrets,
  at most `MAX_REPOS` per run with the thread's own tasks first, and deletes it
  after the run. `AiCliService.runForResult(..., readDir)` gives Claude that
  folder with Read/Glob/Grep only and the writing, shell and web tools denied by
  name (the user's settings may allow some). The prompt (`FitPrompts.appendCode`)
  says code tells HOW, never who did which part, and asks the assistant to name
  what it read so the candidate can confirm it. Such a run narrates between tool
  calls, so the reply parser takes the last JSON object holding its field.
  Only these runs read code; the lesson's generation does not.
- **An accepted story becomes a profile fact**: it is saved through
  `SelfAnswers` under the case's question, so the lesson's generation and every
  later `me` topic read it as an `A` section. What the candidate only said in a
  thread is NOT a fact for the lesson until it is in an accepted story.
- **The lesson** is generated by `SelfTopicGenerator` itself
  (`Options.fit`): the same private folder, rebuild and progress reset as any
  `me` topic, under `prompts/add-fit-topic.md` and with `FitPrompts.lessonBlock`
  (the id to create, each problem with how its discussion ended, the research) in
  place of the PROCEED block. That contract has no "facts are missing" stop: a
  problem with no match is written as an honest gap. A topic created under
  another id than the case's is discarded.
- **Honesty is the point of the contract and of both prompts**: a story is only
  what the candidate did; a `PARTIAL` match says what is different; an
  `INFERRED` problem is said as the candidate's reading of the company, never as
  the company's own words. Do not soften these rules to get "better" matches.
- Frontend: `shell/FitWorkshop.tsx` (problems on the left, the thread on the
  right; polls the case while a reply is due), opened from the 🤝 button of the
  `me` tree and from a fit topic's own "Discuss and rebuild" (which replaces the
  profile-gaps rebuild for these topics). `VacancyController` adds the lesson to
  its company's vacancies, so the company filter shows it.
- Tests: `FitCasesTest` (the choice, the merge, ids as file names, what the two
  replies may carry, the fence, the lesson block).

### Learn by micro-actions

A topic's default learning path is not its long-form explanation but a
Duolingo-style lesson generated from it: `topics/<id>/learning-atoms.json` holds
8-15 "knowledge atoms," each with prediction-first `discovery` exercises and
reinforcement `practice` exercises (multiple choice, true/false, fill-blank,
word-bank, sort-steps, match-pairs). The lesson UI derives a sequence of units
(discovery → practice → boss) rendered as a horizontal, sequentially-unlocked
circle track; Boss Fight units reuse the topic's existing `bossFight` questions
and AI-grading flow. Progress is keyed by the STABLE exercise and boss-question
ids, so editing `learning-atoms.json` only marks the changed exercises
unanswered. Each practice exercise joins a global, cross-topic review pool
(`#/review`) the first time it is answered in a lesson — the lesson does not
have to be finished — and is reviewed on a spaced-repetition schedule (see
Spaced repetition below). The original design and a worked example live in
`plans/learn-by-micro-actions.md` — treat its DDL and review sections as
historical, since the review pool has been reshaped since and `atomsHash`
scoping is gone. The long-form explanation still exists as a "📖 Reference"
view; it is not the primary path once a lesson exists.

### Spaced repetition

`#/review` is not a one-pass list. Each pooled exercise walks a ladder of
intervals (1d → 3d → 1w → 3w → 2mo) and is offered once its date arrives.
Answering correctly climbs a rung; answering wrongly drops ONE rung (a miss at 1w
comes back in 3d; it used to drop to the bottom, which made one slip on a long rung
cost the whole ladder). It is meant to be answered within a window of
`clamp(interval, 12h, 14d)`; missing it is a lapse, which is counted
(`lapse_count`) and shown as "overdue" but moves the ladder exactly like an on-time
answer. A lapse used to restart the ladder even on a correct answer, which punished
remembering over a longer gap than asked; do not bring that back. Walking all five rungs masters the exercise
and it leaves the list for good. The ladder used to open with 1h and 8h rungs;
they were dropped because their 12h windows lapsed overnight and kept exercises
circling the bottom rungs — do not add same-day rungs back.
`DbInitializer` carries the one-shot `srs_ladder_v2` migration for that change
(step indices shifted down by two).

The invariants that are easy to break:

- An exercise enrolls on its FIRST lesson answer, right or wrong
  (`lesson/ReviewEnrollment`, called from `POST /api/lesson/{id}/answer` for
  `context: lesson` only), first due one interval after `answeredAt`. Not on
  lesson completion: waiting for the whole lesson, Boss Fight included, kept
  everything a half-finished topic had taught out of review. Enrollment is
  insert-if-absent — revisits, the mistakes loop and re-answers must never
  touch an existing row's schedule. Only PRACTICE exercises enroll, decided
  from the current atoms file: discovery exercises are asked before their
  concept is taught and lean on their reveal card, so they do not stand on
  their own out of context. On every startup `ReviewEnrollment` also enrolls
  any practice answer that still has no pool row (answers from before this
  rule, or ones skipped while an atoms file was mid-rewrite), as if answered
  then — never at their stored time, or they would arrive already lapsed.

- The ladder lives ONLY in `backend/.../lesson/ReviewSchedule.java`. The
  frontend is handed `step`/`dueAt`/`expiresAt` already computed, so there is no
  mirrored copy to keep in sync (unlike `lessonUnits.ts`). `ReviewScheduleTest`
  pins the policy and is the only safety net the feature has — the migration
  that feeds it cannot be tested, since the project has no database tests.
- `GET /api/review/list` and `/topics` are **invariant over time**: they never
  say what is "due now", they hand over due/expiry instants and the client
  decides against its own clock. That is what lets the PWA cache them, lets the
  per-domain filter and the session cap apply client-side, and makes offline
  review correct. A server-side due filter would also break the domain filter —
  the 30 most overdue could all be `ndm-*` while the user is in `java`, leaving
  an empty queue next to a tree full of due topics.
- A review answer carries `answeredAt` (so an answer queued offline schedules
  from when it was given, not from when the queue drained) and `answerId` (so a
  redelivery is a no-op — the outbox abandons a request after 8s and keeps it
  queued even when the server did process it).
- The FIRST attempt decides the schedule. A wrong answer still requeues in the
  session, but that retry must not be sent again or a correct answer a minute
  later would undo the step down the mistake earned (`gradedIds` in
  `reviewStore`).
- "Nothing due" is the normal state, not an empty pool. There is no "bring the
  answered questions back" button on the screen any more: ▶ in the review tree
  drills a topic's not-yet-due and mastered exercises WITHOUT touching their
  dates, and the only destructive reset lives in the settings dialog behind a
  two-step confirmation.
- `app.review.speed` (default 1.0) multiplies every interval and window so the
  whole ladder can be walked by hand in a minute. The backend warns on startup
  while it is set; rows answered at a fake speed keep fake dates, so a schedule
  reset has to follow.

### Code tasks

A code task is a coding exercise of a TOPIC (not of one atom — that version
kept every task down to one small trap): fix or write `Solution.java` against
hidden tests, at the level of a trap asked in an interview. They live in
`topics/<id>/tasks/<task-id>/` with `kind: practice` (5-15 min, combines a few
ideas) or `kind: final` (15-30 min, the whole topic; at most one per topic,
`CodeTaskValidator.topicProblems`). They are units of the lesson chain, not a
separate tab: `LessonUnits` places practice tasks between practice chunks and
the final task right before the Boss Fight (see the lesson package notes). The
pilot tasks were hand-written, `hashmap/ledger-loses-stock` is the hand-written
final reference, `mass-assignment-data-exposure/profile-patch-trusts-the-entity`
the hand-written reference for the Spring stack; the rest are generated. They do
not replace the old workspace (`#/q/<id>/practice`) and do not enter the review
pool.

Tasks run against the real stack, not imitations of it. Besides visual-runtime,
the child JVM's classpath holds the jars of `task-libs/` (a Gradle project on
the backend's Spring Boot BOM; `:task-libs:syncTaskLibs` copies them to
`task-libs/build/libs`, which `RepoPaths.taskLibJars` reads): Spring MVC with
spring-test's `MockMvc`, Jackson, Bean Validation (Hibernate Validator), Spring
Data JPA with Hibernate, Spring JDBC, H2, and SLF4J routed into JUL. The
project's one source is `taskkit.TaskApp`, the harness side of a task: there
is no Boot, so it does by hand what auto-configuration would (H2 data source,
Hibernate with Boot's `CamelCaseToUnderscoresNamingStrategy`, Spring Data
repositories, `@EnableTransactionManagement`, the learner's classes as beans)
for the classes the harness lists — the default package cannot be scanned —
and `app.mvc()` is `MockMvcBuilders.standaloneSetup` over its controllers. The
learner's code is an `@Entity`, a `JpaRepository` and a `@RestController`; the
harness creates the schema itself (Hibernate creates nothing) and checks rows
through `app.jdbc()`. The prompt forbids home-made annotations, JSON writers and
`Map` repositories. That is why `JavaCodeRunner` compiles with `-parameters`
(Spring MVC needs it for unnamed `@PathVariable`s) and runs the child with a
JUL config that silences Spring's and Hibernate's INFO/WARNING lines, which
would otherwise land in the learner's output. A task run has its own limits
(`app.code-tasks.*`, 15 s and 256 MB; a cold MockMvc + H2 run measured about
1.5 s, 3.3 s with Hibernate), and `TestKit.run(ms, ...)` raises the 1 s per-case limit (capped at
10 s) for the first request that loads Spring's classes. Adding a library is a
line in `task-libs/build.gradle`, plus a line in the prompt's list. Lombok is
one of the task libraries: `JavaCodeRunner` keeps annotation processing off
(`-proc:none`) unless a source mentions `lombok.`, and then runs only Lombok
(`-processorpath`, `RepoPaths.lombokJar`). The prompt asks for `@Getter
@Setter`/`@RequiredArgsConstructor` where a Spring team would use them, records
for DTOs, and hand-written members whenever they are what the task is about.

Task units never hold the unlock frontier (`frontierIndex` skips them): running
code is refused on the phone, so a task must not jam the lesson there. On the
phone the unit says it is solved on the PC and lets the learner continue. The
lesson header carries "⌨ ✨" (generate / more tasks, `.desktop-only`, `java`
topics) next to Reference and ↻.

Generation (`codetask/CodeTaskGenerator`, `prompts/generate-code-tasks.md`,
`AiTask.GENERATE_TASKS`, task key `tasks:<topicId>`) is a multi-step
`GenerationService.startJob`, not a single CLI run: the AI writes into
`topics/<id>/.tasks-draft/`, every draft folder goes through
`CodeTaskValidator`, failures get ONE repair round with the problems listed,
then what passes moves into `tasks/` and the rest is dropped (the draft is
always deleted). Tasks are only ever added; there is no "regenerate", because
replacing a task would orphan its progress. The AI may decide a topic needs
none: it writes `.none` with a reason, kept as `tasks/.none`. `tasksDecided`
(`tasks/` exists) is what bulk generation skips on; `hasTasks` means at least
one task folder. Only `java` topics with a lesson are eligible
(`CodeTaskGenerator.refusal`). Bulk kind `tasks` sits next to `theory` and
`atoms`, in roadmap order.

Topic completion (`progress/TopicCompletion`, pinned by `TopicCompletionTest`):
a topic is passed when its Boss Fight is passed AND its tasks are solved —
unless it was already passed, so tasks generated later never repaint a finished
topic as unfinished. A failed Boss Fight re-answer still takes the mark away.
`TopicCompletionService.recompute` runs after a boss answer and after a solved
task; the lesson recompute only reports `topicCompleted`, and the client
celebrates only what the server says is passed (`finishLesson`,
`codeTaskStore.run`: whoever closes the topic last).

The learner attempts first; each run that reached the tests opens the next hint
(`attempts` in `code_task_progress`, so a compile error spends none); the
debrief and the reference show after solving, or after the last hint so nobody
is left stuck.

The invariants that are easy to break:

- `solved` means more than "all reported cases are green". `TestKit.run` opens
  with `TEST_PLAN` and closes with `TEST_END`, and
  `CodeTaskRunner.interpret` requires no error, `TEST_END`, and nothing left
  unreported: a learner's `System.exit(0)` halfway is a clean exit with green
  cases. Harnesses must therefore use `TestKit.run`, not `TestKit.expect`.
- A failed run keeps what it learned: `TestKit.run` isolates each case on a
  daemon thread with a 1s limit (the comparison and `show()` too, since they call
  the learner's `equals`/`toString`), so one exception or hang fails one case.
- `CodeTaskContractTest` proves every task both ways through the same
  `CodeTaskRunner` as the app: the reference solves it, the starter compiles and
  does not, and each `wrong/*` is rejected by a test rather than by a failed
  run. A test nobody has seen pass and fail proves nothing.
- Tasks hold no atom ids on purpose: a `full` lesson regeneration rewrites the
  atoms, and the chain places tasks by `kind` and `order` alone.
- `CodeTaskValidator` is the single bar for hand-written and generated tasks:
  `CodeTaskContractTest` and the generator both call it. Tighten it there, not
  in one of the callers.
- Do not build the statement from the atoms' `summary`: it usually gives the
  answer away (`avoid-subtraction` names `Integer.compare`). The statement
  describes symptoms; the rules behind them go in the debrief.
- The run endpoint is `POST /api/challenge/task` and generation is
  `POST /api/challenge/tasks/{id}/generate` on purpose: the `/api/challenge`
  prefix is what `RemoteAccessFilter` refuses to remote clients. So tasks are
  desktop-only (the editor in a task unit is `.desktop-only`). A topic with
  tasks therefore cannot be closed from the phone; the lesson banner says so.

### Cheat sheets

A topic's cheat sheet is what the learner reads in the half hour before an
interview: `topics/<id>/cheatsheet.<lang>.md`, 150-300 words (definitions, how
it works, numbers, traps and interview questions), so ten topics fit into half
an hour to an hour.

- Generated from the topic's MAIN explanation (`explanation.<lang>.md`, never a
  theory version 2+) by `cheatsheet/CheatSheetGenerator`
  (`prompts/generate-cheatsheet.md`, `AiTask.GENERATE_CHEATSHEET` on the cheap
  model, key `cheat:<id>`, `POST /api/topics/{id}/cheatsheet/generate`). The
  source is the only source of facts: nothing checks a sheet, and it is read
  minutes before it is said aloud. `CheatSheetText.problems` is the single bar
  (length cap, at least two `## ` sections, no title, Mermaid or images): a
  failing sheet gets one repair round, then the old sheet is put back.
  `CheatSheetContractTest` holds the committed ones to the same bar.
- Each kept sheet starts with `<!-- cheatsheet-source: <hash> -->`, the hash of
  the explanation it was made from (line endings ignored); the page says the
  theory changed when it no longer matches. A sheet without a stamp is never
  called outdated.
- It starts by itself after a single-question topic run (`TopicGenController`,
  not bulk: a chained run would escape the bulk usage gate) and has its own bulk
  kind `cheats`. A `me` or `company` topic gets none generated:
  `CheatSheetRepository` cuts its short answer and key facts out of the
  explanation (by heading, then by position, since headings are localized).
  A topic with a lesson but no sheet shows its atoms' summaries meanwhile.
- `GET /api/topics/{id}/cheatsheet` says where the text came from (`file`,
  `sections`, `atoms`, `none`). The UI: ⚡ in the detail panel's title
  (`#/q/<id>/cheat`, `shell/CheatSheetPanel`), and the reading run
  `#/cheats/...` (`screens/CheatsScreen`, `cheatsheets.ts`) from ⚡ on a tree
  module or category, or "Go over" under the company filter (the employer's
  company topic, then its about-me questions, then the rest). "Read" marks live
  in localStorage per run; every sheet is in the "Download this domain" set.

## Prerequisites

- JDK 21. The backend uses the JDK compiler API, so a JRE is not enough.
  `launcher/find-jdk.ps1` (used by `tray.ps1`, `build-app.ps1` and `dev.ps1`)
  picks a JDK 21 by its `release` file rather than trusting `JAVA_HOME`/`PATH`:
  another Java installer (a JDK 17 for a game did exactly this) may take over
  the machine default, and the jar then dies with UnsupportedClassVersionError.
- Node 18+ and npm.
- Claude Code CLI on `PATH` for Add Topic, Ask AI, style regeneration, and usage
  meter features.
- Local PostgreSQL for progress persistence when running the full app. Copy
  `config/secret.example.yml` to `config/secret.yml` for local credentials.

Never commit `config/secret.yml`, `.dev-pids`, logs, build outputs, `node_modules`,
or `frontend/dist`.

## Common Commands

Use the Windows wrapper in this workspace:

```powershell
.\dev.ps1
```

Starts a fresh backend on `http://localhost:18080` and frontend on
`http://localhost:15173`, after building `visual-runtime` and syncing the
code-task libraries (`:task-libs:syncTaskLibs`). These non-default
ports keep 8080/5173 free for the user's other local projects.

Manual startup:

```powershell
.\gradlew.bat :visual-runtime:jar :task-libs:syncTaskLibs
.\gradlew.bat :backend:bootRun
```

```powershell
Set-Location frontend
npm install
npm run dev
```

Packaged (tray) run — a single JVM on `http://localhost:18080` serving the API and
the built frontend (bundled into the jar under `static/`), with no Vite. Build
once, then launch from the tray:

```powershell
launcher\build-app.ps1
```

This is the mode the in-app settings gear self-updates: the tray supervisor
(`launcher/tray.ps1`) launches the jar with `-Dapp.launcher=tray`, and on a
flagged exit hands off to `launcher/update.ps1` to rebuild and relaunch (see
Backend Notes — the `system` package). `launch.vbs` runs `launcher/tray.ps1`
straight from disk, so edits to `tray.ps1`/`update.ps1` apply on the next launch
with no rebuild; changes to backend or frontend sources need a fresh
`build-app.ps1` because they are baked into the jar.

Validation commands:

```powershell
.\gradlew.bat :visual-runtime:test
.\gradlew.bat :backend:test
```

Focused topic checks:

```powershell
.\gradlew.bat :backend:test --tests "*TopicContractTest"
.\gradlew.bat :backend:test --tests "*TopicExamplesTest"
.\gradlew.bat :backend:test --tests "*LessonAtomsContractTest"
.\gradlew.bat :backend:test --tests "*LessonUnitsTest"
.\gradlew.bat :backend:test --tests "*CodeTaskContractTest"
```

Frontend build check:

```powershell
Set-Location frontend
npm run build
```

There is currently no frontend lint/test script beyond `npm run build`, and
`npm run check:diagrams` (see Mermaid diagrams under Claude and Generation Notes).

## Verification Expectations

- Backend/API/topic changes: run `.\gradlew.bat :backend:test`.
- `visual-runtime/` changes: run `.\gradlew.bat :visual-runtime:test` and usually
  `.\gradlew.bat :backend:test`, because topic examples use the runtime jar.
- Frontend changes: run `npm run build` from `frontend/`.
- New or edited trace topics: run both `:visual-runtime:test` and `:backend:test`
  unless you only changed prose.
- New structural, theory, SQL, or challenge topics: at minimum run
  `.\gradlew.bat :backend:test`.
- New or edited `learning-atoms.json`: run `.\gradlew.bat :backend:test`
  (`LessonAtomsContractTest` validates the file strictly).

If a command cannot be run, say exactly why and what remains unverified.

## Codebase Rules

- Prefer existing patterns and module boundaries. Do not redesign the shell,
  runner, topic system, or build setup unless the task explicitly requires it.
- Keep Java source, Java comments, identifiers, and technical tokens in English.
- The set of content languages lives in one registry per side —
  `backend/.../lang/ContentLanguages.java` and `frontend/src/languages.ts` —
  and adding a language is a one-line change there. Nothing else may hardcode a
  language pair: read text with `Localized.label()` / `tl()` for short labels and
  `Localized.get()` / `tlStrict()` for body content, which reports a missing
  translation instead of silently substituting another language.
- A topic carries content in the languages it declares in `languages:`, which is
  required in every topic.yaml — see Topic Authoring. UI chrome strings
  (`i18n.ts`) are translated for the languages flagged `ui: true`.
- Files contain UTF-8 Cyrillic content. Preserve UTF-8 and avoid bulk rewrites
  caused only by console encoding/mojibake.
- Use stable, deterministic data for examples, tests, SQL seeds, and trace states.
- Keep changes scoped. Ignore unrelated dirty worktree changes.

## Backend Notes

- Main package: `com.interviewlearning`.
- `server.address: ${app.bind-address:127.0.0.1}` in `application.yml` keeps the
  run endpoint off the LAN by default, and it binds the IPv4 loopback ONLY.
  Anything that talks to the backend from outside a browser (launcher probes,
  the Vite `/api` proxy, scripts) must address it as `127.0.0.1`: on Windows
  `localhost` resolves to `::1` first, and connecting there stalls for ~2s
  rather than failing over. Binding elsewhere is only safe together with the
  `remote` package below.
- Forwarded headers are what make the app usable behind Tailscale Serve. That
  proxy terminates TLS, so the browser sends `Origin: https://<host>` while the
  app sees plain http; without X-Forwarded-Proto/Host applied Spring calls that
  cross-origin and answers every POST with 403 "Invalid CORS request". Reads
  keep working (browsers send no Origin on same-origin GETs), which is what made
  it look like the phone was fine while silently recording nothing. They are
  applied by `remote/LoopbackForwardedHeaderFilter` for LOOPBACK PEERS ONLY;
  `server.forward-headers-strategy` is `none` on purpose, because the stock
  `framework` filter trusts them from any caller and rewrites `getRemoteAddr()`
  from X-Forwarded-For — with the server on the LAN, `X-Forwarded-For:
  127.0.0.1` made any Wi-Fi device local. Do not switch it back, and test a
  write from the phone after touching this.
- Controllers live mostly under `backend/src/main/java/com/interviewlearning/api`.
- Topic loading is in `topics/TopicRepository`. It rereads `topics/` from disk on
  requests so new folders appear without a backend restart. It reads `domainId`
  from `topic.yaml` (default `java`) into `TopicSummary`/`TopicDetail`; when
  adding a record component, also update the positional copy in
  `api/TopicController.list()` and the mirrored TS types in
  `frontend/src/engine/traceTypes.ts` (TS fails silently).
- `api/AssistantController` picks its prompt wording per domain (`DomainVoice`
  map: mentor role, grader intro, example technical terms). A new domain that
  should not sound like a Java interviewer needs an entry there.
- `api/TopicAssetController` serves `GET /api/topics/{id}/assets/{*path}` from
  the topic folder for explanation images: image-extension allowlist plus
  path-traversal checks (unit-tested in `TopicAssetControllerTest`). Keep the
  allowlist tight — it is what stops quiz.yaml/harness/ from leaking.
- The runtime loader is lenient, but `TopicContractTest` is strict and should be
  trusted when fixing YAML or topic shape.
- `JavaCodeRunner` compiles code with the JDK compiler API, runs it in a child JVM,
  and extracts `@@TRACE@@` lines through `TraceCollector`.
- Structural topics compile multi-file Java projects and use JavaParser in
  `StructureAnalyzer` to produce class graphs.
- SQL topics run against fresh in-memory H2 databases in PostgreSQL mode. Mission
  results compare user query output to `expectedSql`.
- The `codetask` package (`backend/.../codetask/`, `api/CodeTaskController`) is
  the Code tasks domain above: `CodeTaskRepository` reads `tasks/` per request and
  is the only place request ids become paths, `CodeTaskRunner` decides the
  verdict, `CodeTaskValidator` decides whether a task may exist,
  `CodeTaskGenerator` drafts and promotes generated ones,
  `CodeTaskProgressRepository` persists `code_task_progress`. `harness/`
  and `wrong/` never reach the client; the reference does, held back by the UI
  (same trust model as lesson grading).
- Challenge topics compile learner `Solution.java` with hidden `harness/` files
  and report cases via `visual.TestKit.expect`.
- The `lesson` package (`backend/src/main/java/com/interviewlearning/lesson/`)
  is the "Learn by micro-actions" domain:
  - `LearningAtomsRepository` reads `topics/<id>/learning-atoms.json` per
    request (same no-restart philosophy as `TopicRepository`). It returns empty
    for a missing file, an IO error, a parse error and an empty atom list
    alike — `ReviewController.resolvedRows` must therefore never treat empty as
    "this topic has no exercises" and prune, or a request landing mid
    regeneration would delete the topic's whole repetition schedule.
  - `LessonUnits.derive(...)` turns atoms + boss-fight questions + code tasks
    into the ordered unit sequence (discovery per atom, practice chunked
    round-robin across atoms in groups of `PRACTICE_CHUNK` = 5, capstone,
    mistakes, one boss unit per question; `task` units `t:<id>`: practice task
    k of n after chunk `ceil(k*N/(n+1))`, the final task right before the
    boss units). This algorithm is mirrored in
    `frontend/src/engine/lessonUnits.ts` — a change to one requires the same
    change to the other, and `LessonUnitsTest` pins the exact output.
  - `ReviewSchedule` is the spaced-repetition policy: a `final` class of pure
    static methods with `now` and `speed` as parameters (same shape as
    `bulk/BulkPlanner`), pinned by `ReviewScheduleTest`. `ReviewRepository`
    stays a thin persister — `recordAnswer` is a `@Transactional`
    read-then-write only so the interval table can live in that testable class
    instead of in SQL.
  - `LessonProgressRepository` and `ReviewRepository` persist answers, lesson
    completion, and the global review pool in PostgreSQL (tables in
    `progress/DbInitializer`: `lesson_exercise_answer`, `lesson_progress`,
    `review_pool`, `review_topic_pref`). `review_pool` carries the schedule
    (`srs_step`, `due_at`, `graduated_at`, `lapse_count`, `last_answer_id`);
    `expires_at` is deliberately derived, not stored, so tuning the ladder
    cannot leave the database disagreeing with the code. The old `pending`
    column is kept one release as a read-only witness because nothing can test
    the backfill. `lesson_unit_progress` and `review_session` are dropped.
  - `api/LessonController` serves atoms/state/answer/recompute;
    `api/ReviewController` serves the review list/topics/answer/reset; `api/LessonGenController`
    starts atoms generation through `lesson/LessonGenerator` (a
    `GenerationService.startJob`, task key `atoms:<topicId>`,
    `AiTask.GENERATE_ATOMS`; bulk generation uses it too), reusing
    `GET /api/topics/generate/{taskId}/events` for streaming.
  - After the AI writes the lesson, `LessonGenerator` RUNS the code of every NEW
    or CHANGED `predict_output` exercise with Java code through
    `lesson/verify/SnippetCheck` (wrapped into a `Main` with common imports, run
    twice). A real output that literally matches another option than the marked
    one gets ONE repair round (`SnippetFixPrompt`, short and standalone); a
    repair that breaks the JSON or changes any atom/exercise/option id is rolled
    back. The lesson is kept either way and the task's final message says what
    was confirmed, fixed, or "STILL CONTRADICTED"; `LessonPanel` shows it as a
    dismissible banner. Only new or changed exercises are checked, so an augment
    run never re-raises an old exercise the check cannot settle (one deliberate
    false alarm exists in collections-streams). What it cannot catch: prose
    options, fragments that do not compile as written, and errors of reasoning —
    `ExerciseRunCheck` plus `tools/verify/check_exercises_codex.py` remain the
    module-wide audit for those (see `plans/exercise-verification-collections-streams.md`).
  - Grading of discovery/practice exercises is deterministic and happens on the
    frontend; these endpoints only persist results (same trust model as trace
    mission completion). Boss Fight units reuse the existing AI-graded
    `POST /api/assistant/evaluate` flow and `boss_fight_answer` persistence
    unchanged — Boss Fight questions are not part of the review pool or its
    schedule.
- The `system` package (`backend/src/main/java/com/interviewlearning/system/`)
  is the settings-gear self-update/restart domain:
  - `SystemService` detects deployment capabilities (`supervised` — set only
    when the tray launcher passes `-Dapp.launcher=tray`; `canRebuild` — the
    source tree is present next to the app; `canPull` — a git checkout with an
    upstream), periodically shells out to `git fetch` + `git rev-list --count
    HEAD..@{u}` to cache how many commits the upstream is ahead, and holds a
    random per-process `bootId`.
  - "Update"/"Restart" cannot be done in-process (a running JVM holds its own
    jar open on Windows), so `requestUpdate` writes a `launcher/update.flag`
    sentinel and exits the JVM; the tray supervisor (`launcher/tray.ps1`) sees
    the flagged exit and hands off to `launcher/update.ps1`, which optionally
    `git pull`s, runs `launcher/build-app.ps1`, and relaunches. The frontend
    polls `GET /api/system/status` and reloads once `bootId` changes.
  - `update.ps1` must never wait on anything a build leaves behind. A Gradle
    daemon outlives the build by hours and inherits its handles, so both
    `& child *>> $log` (waits for end-of-stream) and `Start-Process -Wait`
    (waits for the process AND its descendants) hang forever, one line short of
    restarting the app — which is exactly how the Restart button broke. Run each
    step through `Invoke-Step`, which redirects with cmd and waits on that one
    process. For the same reason the relaunch happens BEFORE any failure dialog:
    a modal box in a process with no visible window is invisible to the user and
    would keep the app down until someone dismisses it.
  - `api/SystemController` serves `GET /api/system/status` and
    `POST /api/system/update {pull}` (the latter 409s unless `supervised` and
    the requested capability is present). No PostgreSQL state is involved.
  - `KeepAwakeService` stops Windows from sleeping while AI runs are active
    (refcounted around `AiCliService.runProcess`): it holds a child PowerShell
    process asserting `SetThreadExecutionState(ES_CONTINUOUS |
    ES_SYSTEM_REQUIRED)` and releases it ~90s after the last run ends; the
    helper exits by itself within 30s of the JVM (a killed JVM leaves its
    children running on Windows, and orphans once held the machine awake). Display
    sleep stays allowed; non-Windows is a no-op. Every AI code path must keep
    funneling through `runProcess` for this to hold.
- The `voice` package (`voice/VoiceService`, `api/VoiceController`) is voice
  input for Boss Fight answers and Ask AI questions (one `shell/VoiceInputButton`;
  Ask AI has no question yet, so it passes the topic title as Whisper's hint).
  Dictated text goes in at the textarea's caret (`shell/dictation.ts`), not
  appended with trimmed whitespace, which glued it onto a quoted selection.
  The browser records with `MediaRecorder` until
  Stop (pauses never end it) and posts the whole recording; the PC transcribes
  it in one go with faster-whisper through the python worker
  `tools/voice/transcribe_worker.py`. That is what makes long pauses harmless:
  VAD cuts the silence out and Whisper punctuates the joined speech by meaning,
  which streaming recognisers and the Web Speech API cannot do (they end
  utterances on silence).
  - The worker is long-lived and talks JSON lines over stdin/stdout (no port).
    It holds ONE model, picked by the UI language (`ru` →
    `bzikst/faster-whisper-large-v3-russian`, anything else →
    `large-v3-turbo`), and exits after `app.voice.idle-minutes` idle to give
    the VRAM back: the zeveon-transcriber bot shares the 6 GB GPU. The next
    request restarts it; `/api/voice/warmup`, sent when recording starts,
    hides the model load behind the user's speech.
  - It runs in the zeveon-transcriber venv (found next to this repo, or
    `app.voice.python`) and needs ffmpeg on PATH; without them
    `/api/voice/status` says why and the button stays hidden.
  - `VoiceService.promptFor` builds Whisper's `initial_prompt`: a lead that
    spells sample terms in Latin plus the question. Whisper copies the prompt's
    style, and without the Latin examples Russian speech came out as
    "Хешмэп ... джет ... нол" even for "HashMap ... get ... null".
  - Online-only (`engine/api.ts transcribeVoice`, never the outbox), and the
    microphone needs a secure context like the service worker: https via
    Tailscale or localhost; over http on the LAN the button says so.
- The `remote` package (`backend/src/main/java/com/interviewlearning/remote/`)
  is the only thing standing between this app and a remote shell, because
  `/api/run`, `/api/sql`, `/api/challenge` and `/api/analyze` execute what the
  caller sends and the generation endpoints drive an AI CLI that writes files:
  - `RemoteAccessFilter` refuses every non-loopback request unless
    `app.remote.mode` is set (`direct` = the server itself is bound to the LAN;
    `proxied` = a local proxy such as Tailscale Serve or the Vite dev server
    forwards to 127.0.0.1). The token arrives once as `?token=...` and then
    lives in an HttpOnly cookie, so the SPA's same-origin fetches carry it with
    no frontend changes. Who is local is decided by the TCP peer, not by the
    mode: a non-loopback peer is remote whatever it sends, and a loopback peer
    (Tailscale Serve, Vite) speaks for its client through the LAST
    `X-Forwarded-For` entry — the one the proxy appended; entries left of it
    are the client's own words. That is what lets `direct` binding and a
    Tailscale proxy coexist (`launcher\remote.ps1 tailscale -Lan`).
    `RemoteAccessFilter` runs at `HIGHEST_PRECEDENCE`, before the forwarded
    filter, so it sees the request unrewritten — which is also why its
    bootstrap redirect sets a relative `Location` instead of `sendRedirect()`
    (Tomcat would make it absolute from the loopback hop).
  - Even an authenticated remote client cannot reach the code-execution paths
    unless `app.remote.allow-code-execution` is on. Adding a new endpoint that
    compiles, executes or shells out means adding it to
    `CODE_EXECUTION_PATHS`. The one deliberate exception is `/api/voice/*`
    (the `voice` package): it drives a fixed program fed audio and a text
    hint, never the caller's code, and the phone is where dictation is most
    useful. `RemoteAccessFilterTest` pins that exception.
  - Settings live in `config/secret.yml` (`remote.*`, `app.bind-address`),
    written by `launcher/remote.ps1` into a managed block. The policy is a pure
    function (`RemoteAccessFilter.decide`) pinned by `RemoteAccessFilterTest` —
    change the tests deliberately, never to make a new case pass.
- The `presence` package (`presence/StudyPresence`, `api/PresenceController`)
  tells the owner's voice assistant, Jarvis (`C:\Develop\jarvis`), what the app
  is doing: a tab open, in front, and whether `VoiceInputButton` is recording.
  Jarvis hears the room, and words spoken to this app's voice input are not for
  it. Every tab posts `POST /api/presence` on each change and every 2 s
  (`frontend/src/shell/presence.ts`; best-effort, never queued offline); a tab
  silent for 6 s is gone. `GET /api/presence` answers loopback callers only:
  the Jarvis agent on this PC (`jarvis_sidecar/device_agent.py`, `StudyProbe`)
  reads it every 0.5 s. Nothing is stored. Keep the JSON field names stable;
  the agent reads `open`, `visible`, `recording`, `view` and `tabs`.

## visual-runtime Rules

`visual-runtime` must stay dependency-free. Its jar is placed on the classpath of
learner-written code, so do not add third-party runtime dependencies there.

When adding or changing a `visual.Visual*` model:

- Emit trace events through `Trace.event(event, descEn, descRu, highlight, state)`.
- Use `LinkedHashMap` or deterministic list ordering for trace state.
- Keep event type strings technical and untranslated.
- Make descriptions bilingual.
- Add or update a matching test under `visual-runtime/src/test/java/visual/`.

## Frontend Notes

- Vite alias: import app code from topic visualizers with `@app/...`.
- Topic visualizers are discovered by
  `import.meta.glob('../../../topics/*/visualizer.tsx')` in
  `frontend/src/engine/topicRegistry.ts`.
- The Vite dev server allows importing files outside `frontend/` so topic
  visualizers can live under `topics/`.
- Global app state is primarily in `frontend/src/engine/store.ts`.
- Domains: `buildCatalog(topics, manualQuestions, domainId)` in
  `frontend/src/catalog.ts` builds one domain's tree (`java` seeds the static
  `CATALOG`; other domains start empty and invent categories from topic
  metadata). Use `buildAllCatalogs(...)` for domain-agnostic lookups (route
  resolution in `App.tsx`/`HomeScreen`, review grouping). The review pool is
  scoped to the active domain in `reviewStore.ts` (`activeDomainFilter`).
- The `java` tree follows a learning path, not categories. `frontend/src/roadmap.json`
  lists stages → modules → topic ids in learning order, and `groupByRoadmap(...)` in
  `frontend/src/roadmap.ts` rearranges the catalog into it for `CategoryTree`,
  `ReviewTree` and the bulk-generation order. It is a layer over the catalog on
  purpose: `categoryId` still feeds `TopicPromptBuilder`'s mode heuristics, question
  classification and `manual_question`, so do not replace it with module ids.
  Entries match by topic id because `manual-N` entry ids differ per database. Reorder
  or place a topic by editing the JSON; there is no `order:`-style field for it (a
  topic's `order:` is ignored once it attaches to a catalog question). An item can
  also be a planned question: `{ "planned": "plan-x", "question": {...}, "difficulty":
  2, "categoryId": "...", "optional": true }`. `buildCatalog` turns it into an ordinary
  entry without a topic in that category (which must exist in `CATALOG`), so the
  generate button and bulk generation pick it up and the new topic attaches through
  `catalogId`. It matches by its own entry id, so generating it needs no JSON edit;
  never replace it with the topic id, or `catalogId` would stop finding it. `optional`
  renders a ◇ in the trees. Anything not
  listed — a new topic from Add topic, a manual question without a topic — lands in a
  trailing "Not placed yet" stage, and `RoadmapContractTest` only rejects unknown or
  repeated ids, so an unplaced topic never fails a build. Modules start collapsed;
  the one holding the selection opens as a DERIVED value rather than from an effect,
  or the entry would not be rendered yet when the tree scrolls to it.
- The roadmap map (`shell/roadmap/RoadmapView.tsx`) fills the home DETAIL panel
  whenever no question is picked, so it is the Java landing page and the tree
  stays beside it. `#/` shows it; `#/roadmap/<moduleId>` is a module picked on the
  map, which the question tree opens and scrolls to (`CategoryTree.revealModuleId`)
  — there is no separate module list. `#/tree` is the tree with nothing picked.
  All three stay `view: 'home'`, with `route.map`/`route.moduleId` on the side; the
  module is NOT in `route.id`, because App selects a topic from that. The tree
  header's 🗺 switches a question to the map (on its module) and 📖 back to the
  question last open in that domain. On a phone (one panel) the map is the landing
  screen, while a picked module and `#/tree` show the tree (`hasDetail`).
  Modules carry `pos: [col, row]` (hand-placed, not auto-laid-out, so edges can be
  kept out from under the nodes: check a screenshot after moving one) and `requires`;
  `RoadmapContractTest` rejects shared cells, unknown ids and cycles. Progress skips
  ◇ questions, so a module of only ◇ shows a count instead of `0/0`.
  `shell/PanZoom.tsx` moves the content with one CSS transform and must capture the
  pointer only after a real drag: capturing on press retargets the click to the
  surface, so the node buttons inside could never be pressed.
- `shell/Markdown.tsx` takes an optional `assetBase` prop that resolves
  relative image paths (`images/x.png`) against
  `/api/topics/<id>/assets`; the theory panel passes it, dialogs don't.
- Localized labels should use `tl(...)`, `ui(...)`, and `useLang` from `@app/i18n`.
- Visualizers are pure React components of the current trace event and language.
  They must not call the backend or run Java.
- The lesson mode lives in `frontend/src/engine/lessonStore.ts` (current lesson,
  unit/exercise navigation, saved answers keyed by exercise id so revisiting a
  unit restores what was answered) and `frontend/src/engine/reviewStore.ts`
  (global review run, its `due`/`ahead` modes, and the derived schedule state).
  Types are in `lessonTypes.ts`; grading is deterministic and shared between the
  lesson and review via `grading.ts`; unit derivation is mirrored from the
  backend in `lessonUnits.ts` (see Backend Notes — keep both in sync). The
  repetition ladder is NOT mirrored: the server sends the dates already computed.
- What is due grows with the wall clock, so `reviewStore` keeps a `clock` field
  bumped by a timer plus `visibilitychange`/`focus`, and every derived count
  (`topicCounts`, `useReviewBadge`) reads it. Without that the badge reads 0 all
  night while forty exercises come due behind it.
- `engine/duration.ts` formats countdowns ("3 ч 12 м"). Unit abbreviations are
  i18n keys, never a `lang === 'ru'` check — that would be a second place to
  edit when a language is added.
- Lesson UI components live under `frontend/src/shell/lesson/`: `LessonPanel`
  (default view of a topic's right panel once `TopicDetail.hasAtoms` is true),
  `UnitTrack` (the circle row; locked/current/done, and done-with-a-mistake
  renders red with `✗` via `unitHasMistake`), `ExerciseCard` (dispatches to
  `exercises/*` per exercise type), and `BossFightUnit`. The Boss Fight
  grading form itself is shared with the standalone dialog via
  `frontend/src/shell/BossQuestionForm.tsx` — do not duplicate that logic.
- The completion fireworks (`shell/Celebration.tsx`) are raised only by
  `celebrateTopic()` in `store.ts`, which fires once per topic per session:
  finishing a topic is reported twice, by the boss answer response and by the
  lesson recompute that follows it, so the trigger must be idempotent rather
  than a flag flip. A topic that has a lesson celebrates from `finishLesson`
  in `lessonStore.ts` when the LESSON completes; one without a lesson from
  `BossQuestionForm` when the last boss question passes. Both are gated on
  "it was not already finished when it was opened" — which is why `loadLesson`
  takes the boss half of lesson completion from the server instead of deriving
  it from boss results that are still being fetched.
- `ReviewScreen` (`#/review`) reuses `ExerciseCard` outside the lesson context.
  Its idle state is not "you are done" but one of three: a backlog left over
  from the batch cap, nothing due plus when the next repetition lands, or an
  empty pool. `ReviewTree` shows `due · waiting · mastered` per topic and a ▶
  that drills one ahead of schedule.
- The settings gear (`frontend/src/shell/SettingsButton.tsx`, in every screen's
  header) opens `SettingsDialog` (Update = git pull + rebuild + restart; Restart
  = rebuild from local files + restart). `frontend/src/engine/systemStore.ts`
  polls `GET /api/system/status` for the commits-behind badge and drives the
  update: it POSTs, then polls for a changed `bootId` and reloads. `UpdatingOverlay`
  covers the screen while the backend rebuilds (see Backend Notes — the `system`
  package). Buttons disable themselves per the status capabilities.
- Router (`frontend/src/engine/router.ts`) routes: `#/q/<id>` (the view picked
  last, `engine/topicView.ts` in localStorage, so walking the tree keeps the
  lesson, reference or cheat sheet open; links to a topic should use this
  form), `#/q/<id>/lesson` (lesson if one exists, else theory),
  `#/q/<id>/theory` (forces the reference explanation), `#/q/<id>/cheat`;
  each explicit one becomes the remembered view,
  `#/q/<id>/practice` (trace/structural/sql/challenge workspace — the "Go to
  practice" button is hidden for `trace` topics once a lesson exists, but the
  route still works),
  `#/review` (global review).
- Colour tokens carry a ROLE, not just a hue, and the light theme is where
  getting that wrong shows: `--accent` paints a surface (a filled button, a
  progress bar) so it must stay light, `--accent-ink` writes or draws on one so
  it must stay dark, and `--mark-*` are the vivid variants for pure decoration
  (difficulty stars), which only need 3:1 rather than the 4.5:1 of text. Using a
  single accent for all three is what made the light theme muddy. Never hardcode
  a palette value in a rule — a literal `rgba(86, 211, 100, …)` is a dark-theme
  green that silently follows the user into the light theme.
- Mobile/touch profile: the same components in one column, driven entirely by
  the media queries at the end of `frontend/src/styles.css` — there is no
  second UI and no JS width check. Rules:
  - A screen whose desktop shape is "list + detail" (home, review) puts
    `has-detail` on its `.home-main` container; under 860px that hides
    `.home-tree-panel` or `.home-detail-panel` so exactly one is on screen.
    The home screen derives it from the selected question, the review screen
    from a `☰` toggle.
  - Elements that belong to only one profile use `.mobile-only` /
    `.desktop-only` instead of conditional rendering.
  - The workspace `.main` stacks into one scrolling column; Monaco needs an
    explicit `.editor-wrap` height there because it fills its container.
  - Any new interaction must work without a mouse: HTML5 drag-and-drop never
    fires on touch, which is why `SortSteps` also has arrow buttons. Inputs
    stay >= 16px on phones or iOS zooms the page on focus, and full-viewport
    boxes use `dvh` plus `env(safe-area-inset-*)`.
  - A `.dialog-backdrop` closes through `useBackdropClose` (`shell/backdropClose.ts`),
    never a bare `onClick={onClose}`: a touch browser delivers the click of the
    tap that OPENED a dialog to the new backdrop under the finger, so the
    dialog vanished at once (seen in a VR headset with the selection 💬).
- PWA / offline (`frontend/src/engine/offline/`, `offlineStore.ts`, and the
  `VitePWA` block in `vite.config.ts`). The app installs to a phone home screen
  and keeps working with the PC switched off. Rules that are easy to break:
  - The service worker only exists in a **secure context**: `https://` (what
    Tailscale Serve provides) or `localhost`. Over plain `http://<lan-ip>` there
    is no worker and no offline — the settings dialog says so instead of
    offering buttons that would do nothing. `npm run dev` generates no worker
    either; use `npm run preview` (port 4173, same `/api` proxy) to exercise it.
  - `runtimeCaching` matchers are inlined into the generated worker **as source
    text**: a matcher that references anything from `vite.config.ts` throws at
    match time and silently stops serving from the cache. Keep every matcher
    self-contained.
  - Cache names are a contract between `vite.config.ts` (what the worker reads)
    and `engine/offline/cache.ts` (what "Download this domain" writes). Renaming
    one without the other leaves a full cache nothing reads.
  - `?token=...` is in `navigateFallbackDenylist`: that navigation must reach
    `RemoteAccessFilter` to get the cookie, and a precached shell would 401 on
    every call instead.
  - Only pure-persistence writes may go through `engine/offline/outbox.ts`
    (lesson/review answers — grading is deterministic and already done on the
    client). Anything whose response the UI needs — AI grading, generation,
    running code — stays online-only and must fail loudly instead of queueing.
    So is anything DESTRUCTIVE: resetting the repetition schedule is a plain
    online-only fetch, because a wipe sitting in the queue would land an hour
    later, after a review session, and silently discard it. (The old
    `review-restart` kind is gone for exactly that reason.)
    `lessonStore.loadLesson` replays the queue over the server state, so an
    answer given offline survives a cold start.
  - The outbox writes to IndexedDB BEFORE it touches the network, every request
    carries a timeout, and 401/403 are retryable rather than dropped. Each of
    those three rules exists because breaking it silently destroyed a full
    lesson of progress: an unreachable host does not refuse a connection, it
    swallows the request, so a queue that only fills on `fetch` rejection stays
    empty while the answers live in a tab that is about to be reloaded; and a
    permission error is about who is asking, not about what was sent.
  - Online-ness means "the backend answered", not `navigator.onLine`: the normal
    case is a phone happily on Wi-Fi while the PC is asleep. `offlineStore`
    combines both, fed by outbox results and the `/api/system/status` poll.

## Topic Authoring

Before adding or significantly editing a topic, read:

- `prompts/topic-contract.md`
- `prompts/add-topic.md`
- `prompts/mermaid-guide.md` when editing explanations with diagrams
- `prompts/generate-learning-atoms.md` when authoring or editing a topic's
  `learning-atoms.json`
- `prompts/generate-code-tasks.md` when authoring or editing code tasks

The topic `id` in `topic.yaml` must match the folder name. New topics must include
`categoryId`, `difficulty`, and usually `assistantExample`. Topics outside the
Java domain also set `domainId` (kebab-case; enforced by `TopicContractTest`)
and prefix their id with the domain (e.g. `ndm-scalability`) so ids stay
globally unique. An optional `order:` (e.g. the lecture number; ndm topics use
1-16) sorts entries within a category before difficulty and puts invented
categories in first-lecture order; topics without it (all Java topics) keep
sorting by difficulty. Explanations may embed images: put files under
`topics/<id>/images/` and reference them with relative links
(`![...](images/x.png)`) — `TopicContractTest` fails on links to missing files.

Known modes (the required explanation files are one per declared language —
both `explanation.en.md` and `explanation.ru.md` unless `languages:` narrows it):

- `trace` (default): runnable `Playground` examples plus trace visualizer.
  Required: `topic.yaml`, `explanation.en.md`, `explanation.ru.md`,
  `examples/*.java`, `visualizer.tsx`, `trace-schema.json`, `quiz.yaml`.
- `structural`: design-pattern/class-relationship practice. Required:
  `topic.yaml`, explanations, `starter/*.java`, `quiz.yaml`. Omit examples,
  visualizer, trace schema, and visual-runtime models.
- `theory`: explanation plus Boss Fight only. Required: `topic.yaml`,
  explanations, `quiz.yaml` with `bossFight`. Omit missions and editor/runtime
  files.
- `sql`: seeded SQL query playground. Required: `topic.yaml`, explanations,
  `starter/schema.sql`, `starter/query.sql`, `quiz.yaml`.
- `challenge`: coding kata. Required: `topic.yaml`, explanations,
  `starter/Solution.java`, `harness/Main.java`, `quiz.yaml`.

Any mode may additionally have `learning-atoms.json`, generated from the
topic's existing explanation (normally via the app's "✨ Generate lesson"
button, which drives `AiTask.GENERATE_ATOMS` and
`prompts/generate-learning-atoms.md`; hand-authoring is fine too). It is
optional — its presence is what makes `TopicDetail.hasAtoms` true and switches
the topic's default view from theory to the micro-actions lesson. Rules when
authoring one by hand: 8-15 atoms, each with >= 1 `discovery` and >= 2
`practice` exercise; every id (atoms and exercises) is kebab-case and unique
across the whole file; every exercise has bilingual `prompt` and `feedback`
(short one-line verdicts); every discovery exercise has a `reveal` teaching card
(Markdown, may embed a fenced ```mermaid``` diagram) that defines new terms,
gives the "why", and shows a worked example/diagram — this is where the concept
is actually taught, so terms must be introduced in a `reveal` before any later
exercise tests them; each atom's `practice` ramps recognition → arrange →
produce (fill_blank supports multiple `blanks`); the LAST atom is a
`"capstone": true` synthesis atom whose practice the engine renders as a final
block (unit kind `capstone`, ids `c1`..) right before the Boss Fight; exercises
are neutral in tone
(ignore any generation-style analogies baked into the source explanation) and
must be answerable standalone, since practice exercises are later reused out of
context in the global review pool. `LessonAtomsContractTest` enforces the exact
shape per exercise type — trust it over hand-written JSON.

For all topics:

- Every visible string must exist in every language the topic declares.
  `languages:` in topic.yaml is required and is a non-empty list of registered
  codes; most topics carry `[en, ru]`. A single-language topic writes translatable
  YAML fields as plain strings, has only `explanation.<lang>.md`, and fills only
  that language's key in bossFight entries and `learning-atoms.json`. Loaders no
  longer mirror one language into another: short labels fall back at read time,
  while theory, lessons and boss questions show a "no text in this language"
  state instead. The language picker sits next to the style selector in every
  generation row (topic, new theory version, lesson, Add topic); the choice is
  global and persisted, and at least one language always stays selected. For an
  existing topic it is narrowed to what the topic has
  (`ContentLanguages.effective`), except when regenerating a version, which may
  add a language the topic lacks.
- A theory version stores its text per language (`theory_version_text`); the
  version bar shows a chip per language it has and a `+XX` button that
  translates it into a missing one. For version 1 that writes
  `explanation.<lang>.md` and adds the code to topic.yaml through
  `TopicYamlEditor`, which edits that single line and leaves the rest of the
  file byte-identical (never a snakeyaml re-dump — it would destroy comments and
  block scalars).
- `bossFight` questions need stable unique ids. Do not reuse an old id for a new
  question.
- YAML values containing `: `, `#`, quotes, or leading punctuation should be
  single-quoted.
- Java examples should be small, deterministic, and teach one idea each.
- Mermaid diagrams must use valid Mermaid 11 syntax and translated labels in each
  language file. `MermaidContractTest` parses every one under `topics/` with
  Mermaid itself.
- Cross-links use `[label](topic:<id>)` or `[label](catalog:<id>)` and must point
  to real ids only.

A code task is generated (see Code tasks) or authored by hand under
`topics/<id>/tasks/<task-id>/`; `prompts/generate-code-tasks.md` is the
contract for both: `task.yaml` (`kind`, `order`, and `title`, `statement`, `hints` of at
least two, `debrief` in every language the topic declares), `starter/Solution.java`,
`reference/Solution.java`, `harness/Main.java` calling `TestKit.run`, and at least
one `wrong/<name>/Solution.java` holding a plausible mistake that compiles. The
folder name is the task's stable id.

## Existing Topic References

Use these as templates:

- Trace topic: `topics/hashmap/`
- Structural topic: `topics/strategy/`
- Theory topic: `topics/design-patterns-overview/`
- Non-Java (domain) theory topic with images: `topics/ndm-scalability/`
- Single-language topic (`languages: [ru]`): `topics/qa-test-estimation-task/`
- SQL topic: `topics/sql-many-to-many/`
- Challenge topic: `topics/algo-max-pair-product/`
- Code task: `topics/hashmap/tasks/vanishing-route/` (practice) and
  `topics/hashmap/tasks/ledger-loses-stock/` (final); on the Spring stack
  (MockMvc, Jackson, validation, H2):
  `topics/mass-assignment-data-exposure/tasks/profile-patch-trusts-the-entity/`
- `learning-atoms.json` (micro-actions lesson): `topics/hashmap/learning-atoms.json`
  — the canonical quality reference for lesson generation (the generator prompt
  points the model at it). Keep it exemplary: if you change how lessons should
  look, update this file to match so it stays the gold standard.

## Claude and Generation Notes

The backend uses the Claude Code CLI for generation and assistant flows. Relevant
settings are under `app.ai.*` (legacy `app.claude.*` still works as a fallback)
and `app.usage` in `backend/src/main/resources/application.yml`.

The header usage bars (`usage/UsageService`, `app.usage`) exist for Claude and
Codex. Claude's come from Anthropic's OAuth usage endpoint; Codex's from
`codex app-server` (JSON-RPC on stdio, request `account/rateLimits/read`, no
model run) through `usage/CodexRateLimits`, which tells the 5-hour and weekly
windows apart by `windowDurationMins`. app-server is experimental: an answer of
another shape is "no reading", never an error, and after a codex-cli update
`CodexRateLimitsLiveCheck` (`-Dverify.codexLimits=codex.cmd`) checks the real
CLI. `UsageService.fetch` picks the source by provider because the bulk loop
reads limits for whatever provider it runs on. On Windows npm installs codex as
`codex.cmd`, which `ProcessBuilder` does not find by the bare name `codex`, so
`AiCliService.candidates` tries both.

Claude models are configured as tier aliases (`sonnet`, `opus`), not pinned ids,
so a new model release needs no config change. `AiCliService` passes the
configured value to `--model` verbatim and separately caches the concrete id the
CLI reports (`system`/`init` and `assistant` stream events) under that alias;
`modelFor(...)` returns the cached id when known, which is what lands in
`aiModel` of generated `topic.yaml` / `learning-atoms.json` / theory versions.
Do not re-pin these to exact model ids.
The cache is empty until the first run after a restart reports a model, so that
run's prompt still names the alias; `generation/ModelStamp` rewrites an `aiModel`
equal to the configured alias in the files the run wrote (topic.yaml, the lesson,
promoted task.yaml) once the run is over. It never touches what the CLI is
given. Pseudo-models such as `<synthetic>` (CLI-made error messages) are not
cached.

Topic generation is intentionally constrained by `prompts/add-topic.md`. Do not
loosen the contract unless you also update tests and the app logic that relies on
the topic shape.

Mermaid diagrams are checked by parsing, not by eye. A diagram Mermaid cannot
parse is shown as raw source, silently (`MermaidBlock` falls back), so eleven of
them sat in four topics unnoticed until 2026-12-07 (`;` in a sequence message,
`-` deactivating the sender, `FK_UK`). `frontend/scripts/check-mermaid.mjs`
(`npm run check:diagrams [paths]`) runs the app's own `mermaid.parse` under Node
over `*.md` and the strings of `*.json` (a stubbed DOMPurify, since nothing is
rendered). The backend calls it as `generation/MermaidCheck`:

- `generation/DiagramRepair` is the step after a generation: check what the run
  wrote, give the broken diagrams ONE repair round (`MermaidFixPrompt`), keep the
  content either way and say "STILL BROKEN: <file> <where>" in the final message,
  which the lesson panel shows as a warning. Without Node or
  `frontend/node_modules` it reports "Diagrams not checked" instead of failing.
- Topics of the public domains (tree question, Add topic, bulk theory) run as the
  `generation/TopicRun` job for that step; a stop still deletes the folders the
  run added. `LessonGenerator` runs it after the code check, rolling a repair
  back when it breaks the JSON or an id, like the snippet repair.
- `me`/`company` topics run it at the end of their job, after `run()` (which
  their tests pin step by step), with the generator's `problems` as the shape a
  repair must keep. Theory versions 2+ and translations (`VersionController`,
  synchronous) run it on the AI's temp files before saving; the outcome only
  reaches the log there.
- `MermaidContractTest` catches what is committed under `topics/`; it is skipped
  without Node. Private topics are checked only at generation.

Every generation row has an optional "note for the AI" (`shell/AiNoteInput`):
the tree question and Add topic send it as `note` (`TopicGenSpec`), a new theory
version as `note` of `RegenerateRequest`, a lesson as the existing `comment`.
`generation/LearnerNote` appends it LAST, after the contract, under "THE LEARNER
ASKS FOR", so it reads as a request within the rules; for a theory version it
explicitly overrides "keep the same content" where it asks to add or cut.
Bulk generation sends none.

A running generation can be stopped (■ in `shell/GenerationView`,
`POST /api/topics/generate/{taskId}/cancel`). `GenerationTask.cancel` kills the
CLI with its descendants (the CLI's own shells would keep writing files), later
`Steps.ai` calls of a job fail at once, and the task ends as `error` with
`GenerationTask.STOPPED` whatever its run reports afterwards. Each kind undoes
its half-written output: a topic run deletes the `topics/` folders that appeared
since it started (`NewTopicDirs`, skipped while another topic generation runs,
since the folder could be that run's), `LessonGenerator` puts the previous
`learning-atoms.json` back, and `CodeTaskGenerator` promotes nothing. A new
multi-step job must check `Steps.cancelled()` before it commits anything.

A finished generation commits its own output (`generation/GitAutoCommit`,
`app.generation.auto-commit`, on by default): a topic run its new `topics/`
folders plus the `visual-runtime/` files it created or changed (ones already
dirty at its start stay out), a lesson `learning-atoms.json`, code tasks the
topic's `tasks/`, a version-1 translation its explanation file and `topic.yaml`.
It commits by pathspec (`git commit -- <paths>`), so the user's staged or
unstaged work and another run's files never ride along, and it never pushes.
The result line ("Committed abc1234: ...", or why not) goes into the task log.
A stopped or failed run commits nothing, and a topic run is not committed while
another topic generation runs, for the same reason `NewTopicDirs` does not
delete then. New versions (2+) live in PostgreSQL, so there is nothing to commit.

Lesson (`learning-atoms.json`) generation is likewise constrained by
`prompts/generate-learning-atoms.md` and follows the same detached-task pattern
as topic generation and theory-version regeneration
(`lesson/LessonGenerator`, `api/LessonGenController`): the AI writes the
JSON file directly rather than streaming it to stdout, to avoid the Windows
Cyrillic stdout-mangling issue that theory-version regeneration also works
around.
