package com.interviewlearning.me;

import com.interviewlearning.ai.AiCliService;
import com.interviewlearning.ai.AiTask;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.generation.GenerationService;
import com.interviewlearning.generation.GenerationTask;
import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.me.FitCases.Case;
import com.interviewlearning.me.FitCases.Incoming;
import com.interviewlearning.me.FitCases.Message;
import com.interviewlearning.me.FitCases.Problem;
import com.interviewlearning.me.ProfileSnapshot.Section;
import com.interviewlearning.topics.PrivateDomains;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * The "company fit" work: a case per vacancy ({@link FitCases}), the mapping of the company's
 * problems onto the candidate's experience, the discussion of each one, and the lesson.
 *
 * <p>The order of a case's life:
 * <ol>
 *   <li>the Job Search App orders it with the deep research of the company ({@link #order});</li>
 *   <li>the <b>mapping</b> runs in the background: one strong read-only run proposes, for every
 *       problem, the experience that answers it and opens its thread;</li>
 *   <li>the candidate <b>discusses</b> each problem ({@link #say}): answers, asks back, brings
 *       something the profile lacks. Each message gets one strong read-only reply. The assistant
 *       can only propose a story; the candidate settles the thread ({@link #accept},
 *       {@link #noMatch}), and may reopen it at any time;</li>
 *   <li>the <b>lesson</b> is a {@code me} topic generated from the case ({@link #generate}) by
 *       {@link SelfTopicGenerator} under its own contract. An accepted story is saved as the
 *       candidate's own answer ({@link SelfAnswers}) and so becomes a profile fact for this and
 *       every later {@code me} topic;</li>
 *   <li>the case stays: a thread continued later, then "rebuild", regenerates the lesson in place.</li>
 * </ol>
 *
 * <p>Nothing here writes a file but the case's own: the AI runs are read-only and answer JSON.
 */
@Service
public class FitService {

    private static final Logger log = LoggerFactory.getLogger(FitService.class);

    /** The interview question the lesson answers, and the key its accepted stories are saved under. */
    static String question(Case fitCase) {
        return "How does your experience relate to what " + fitCase.company + " does and to its main problems?";
    }

    /** What the Job Search App sends. */
    public record Order(Long vacancyId, String company, String role, String note, String research,
                        List<String> stack, List<Incoming> problems, String provider, String uiLanguage) {
    }

    private final FitCases cases;
    private final ProfileSnapshot profile;
    private final SelfAnswers answers;
    private final AiCliService ai;
    private final SelfTopicGenerator selfTopics;
    private final GenerationService generation;
    private final RepoPaths repoPaths;

    /** One at a time: a mapping and a reply of the same case must not write over each other. */
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "fit-discussion");
        thread.setDaemon(true);
        return thread;
    });

    private final Object lock = new Object();

    public FitService(FitCases cases, ProfileSnapshot profile, SelfAnswers answers, AiCliService ai,
                      SelfTopicGenerator selfTopics, GenerationService generation, RepoPaths repoPaths) {
        this.cases = cases;
        this.profile = profile;
        this.answers = answers;
        this.ai = ai;
        this.selfTopics = selfTopics;
        this.generation = generation;
        this.repoPaths = repoPaths;
    }

    /** A mapping or a reply that was running when the app stopped will never finish: unlock it. */
    @PostConstruct
    void recoverInterrupted() {
        synchronized (lock) {
            for (Case fitCase : cases.all()) {
                if (FitCases.recoverInterrupted(fitCase)) {
                    try {
                        cases.save(fitCase);
                        log.info("Fit case {}: cleared a run interrupted by the restart", fitCase.id);
                    } catch (IOException e) {
                        log.warn("Could not save the fit case {}: {}", fitCase.id, e.getMessage());
                    }
                }
            }
        }
    }

    public List<Case> all() {
        return cases.all();
    }

    public Optional<Case> get(String id) {
        return cases.get(id);
    }

    /** Whether the case's lesson exists. */
    public boolean hasTopic(Case fitCase) {
        return fitCase.topicId != null && Files.isDirectory(repoPaths.privateTopicsDir().resolve(fitCase.topicId));
    }

    /**
     * Creates the vacancy's case, or brings an existing one up to a new research (threads the
     * candidate has worked on are kept — {@link FitCases#merge}), and starts the mapping of the
     * problems that have no thread yet.
     *
     * @throws IllegalArgumentException with a reason the caller shows when the order cannot be taken
     */
    public Case order(Order order) throws IOException {
        String company = FitCases.clean(order.company(), 200);
        String research = FitCases.clean(order.research(), FitCases.MAX_RESEARCH);
        if (company.isEmpty() || order.vacancyId() == null) {
            throw new IllegalArgumentException("The company name or the vacancy id is missing.");
        }
        if (research.length() < 400) {
            throw new IllegalArgumentException("The company research is missing or too short: a fit lesson is "
                    + "built on what the company works on, never on the AI's own knowledge of it.");
        }
        List<Problem> chosen = FitCases.choose(order.problems());
        if (chosen.isEmpty()) {
            throw new IllegalArgumentException("The research names no problems or tasks to work on.");
        }
        Optional<String> noProfile = profile.problem();
        if (noProfile.isPresent()) {
            throw new IllegalArgumentException(noProfile.get());
        }
        Case fitCase;
        synchronized (lock) {
            String id = FitCases.caseId(company, order.vacancyId());
            String now = Instant.now().toString();
            fitCase = cases.get(id).orElseGet(() -> {
                Case created = new Case();
                created.id = id;
                created.createdAt = now;
                return created;
            });
            fitCase.vacancyId = order.vacancyId();
            fitCase.company = company;
            fitCase.role = FitCases.clean(order.role(), 200);
            fitCase.note = FitCases.clean(order.note(), FitCases.MAX_NOTE);
            fitCase.research = research;
            fitCase.stack = order.stack() == null ? new ArrayList<>() : order.stack().stream()
                    .map(name -> FitCases.clean(name, 80)).filter(name -> !name.isEmpty()).distinct()
                    .limit(FitCases.MAX_STACK).collect(Collectors.toCollection(ArrayList::new));
            fitCase.problems = FitCases.merge(fitCase.problems, chosen);
            fitCase.topicId = FitCases.topicId(company);
            fitCase.updatedAt = now;
            if (fitCase.problems.stream().anyMatch(FitService::unmapped)) {
                fitCase.mapping = "RUNNING";
                fitCase.mappingError = null;
            }
            cases.save(fitCase);
        }
        if ("RUNNING".equals(fitCase.mapping)) {
            String id = fitCase.id;
            executor.submit(() -> map(id, provider(order.provider()), order.uiLanguage()));
        }
        return fitCase;
    }

    /** Runs the mapping again for the problems that still have no thread (after a failure). */
    public Optional<Case> remap(String id, String provider, String uiLanguage) throws IOException {
        synchronized (lock) {
            Optional<Case> found = cases.get(id);
            if (found.isEmpty() || "RUNNING".equals(found.get().mapping)
                    || found.get().problems.stream().noneMatch(FitService::unmapped)) {
                return found;
            }
            found.get().mapping = "RUNNING";
            found.get().mappingError = null;
            cases.save(found.get());
        }
        executor.submit(() -> map(id, provider(provider), uiLanguage));
        return cases.get(id);
    }

    private static boolean unmapped(Problem problem) {
        return problem.messages.isEmpty() && FitCases.OPEN.equals(problem.status);
    }

    private void map(String id, String provider, String uiLanguage) {
        try {
            Case snapshot = cases.get(id).orElseThrow();
            List<Problem> todo = snapshot.problems.stream().filter(FitService::unmapped).toList();
            if (todo.isEmpty()) {
                // A second order queued behind a mapping that already covered everything: asking
                // the AI about no problems would read as an unreadable reply and fail the case.
                update(id, fitCase -> {
                    fitCase.mapping = "DONE";
                    fitCase.mappingError = null;
                });
                return;
            }
            List<Section> all = allSections();
            Set<String> known = all.stream().map(Section::ref).collect(Collectors.toSet());
            TopicGenSpec spec = new TopicGenSpec(FitPrompts.pickerQuestion(snapshot), null, null, null, null, null,
                    provider, null, PrivateDomains.ME, null);
            List<Section> chosen = pick(spec, all, prompt -> ai.runForResult(provider, prompt, AiTask.ASSISTANT));
            Set<String> ids = todo.stream().map(p -> p.id).collect(Collectors.toSet());
            List<Section> first = chosen;
            FitPrompts.Mapping mapping = FitPrompts.parseMapping(ask(provider, chosen, List.of(),
                    code -> FitPrompts.mapper(snapshot, todo, first, all, uiLanguage, false, code)), ids, known);
            if (mapping.readable() && !mapping.need().isEmpty()) {
                chosen = with(all, chosen, mapping.need());
                List<Section> second = chosen;
                mapping = FitPrompts.parseMapping(ask(provider, chosen, mapping.need(),
                        code -> FitPrompts.mapper(snapshot, todo, second, all, uiLanguage, true, code)), ids, known);
            }
            if (!mapping.readable() || mapping.problems().isEmpty()) {
                throw new IllegalStateException("The assistant's reply could not be read.");
            }
            List<String> picked = chosen.stream().map(Section::ref).toList();
            String hash = SelfGapsCache.profileHash(profile.sections());
            FitPrompts.Mapping result = mapping;
            update(id, fitCase -> {
                String now = Instant.now().toString();
                for (FitPrompts.Mapped mapped : result.problems()) {
                    fitCase.problem(mapped.id()).filter(FitService::unmapped).ifPresent(problem -> {
                        problem.verdict = mapped.verdict();
                        problem.refs = new ArrayList<>(mapped.refs());
                        problem.story = mapped.story();
                        problem.status = mapped.story().isEmpty() ? FitCases.OPEN : FitCases.PROPOSED;
                        problem.messages.add(new Message(FitCases.AGENT, mapped.message(), now));
                    });
                }
                fitCase.pickedRefs = new ArrayList<>(picked);
                fitCase.profileHash = hash;
                boolean left = fitCase.problems.stream().anyMatch(FitService::unmapped);
                fitCase.mapping = left ? "FAILED" : "DONE";
                fitCase.mappingError = left ? "The assistant skipped some problems; run the check again." : null;
            });
        } catch (Exception e) {
            log.warn("Fit mapping of {} failed: {}", id, e.getMessage());
            update(id, fitCase -> {
                fitCase.mapping = "FAILED";
                fitCase.mappingError = String.valueOf(e.getMessage());
            });
        }
    }

    /**
     * The candidate's message in a problem's thread; the assistant's reply is written in the
     * background and the problem is {@code pending} until it is there. A settled thread reopens.
     */
    public Optional<Case> say(String id, String problemId, String text, String provider, String uiLanguage)
            throws IOException {
        String message = FitCases.clean(text, FitCases.MAX_MESSAGE);
        if (message.isEmpty()) {
            throw new IllegalArgumentException("The message is empty.");
        }
        synchronized (lock) {
            Optional<Case> found = cases.get(id);
            Optional<Problem> problem = found.flatMap(c -> c.problem(problemId));
            if (problem.isEmpty()) {
                return Optional.empty();
            }
            if (problem.get().pending) {
                throw new IllegalArgumentException("The assistant is still answering the previous message.");
            }
            if (problem.get().messages.size() >= FitCases.MAX_MESSAGES) {
                throw new IllegalArgumentException("This discussion is full. Accept the story or mark it as no match.");
            }
            problem.get().messages.add(new Message(FitCases.ME, message, Instant.now().toString()));
            problem.get().pending = true;
            problem.get().error = null;
            if (!FitCases.OPEN.equals(problem.get().status) && !FitCases.PROPOSED.equals(problem.get().status)) {
                problem.get().status = FitCases.OPEN;
            }
            found.get().updatedAt = Instant.now().toString();
            cases.save(found.get());
        }
        executor.submit(() -> reply(id, problemId, provider(provider), uiLanguage));
        return cases.get(id);
    }

    private void reply(String id, String problemId, String provider, String uiLanguage) {
        try {
            Case snapshot = cases.get(id).orElseThrow();
            Problem problem = snapshot.problem(problemId).orElseThrow();
            List<Section> all = allSections();
            Set<String> known = all.stream().map(Section::ref).collect(Collectors.toSet());
            List<Section> chosen = sectionsFor(snapshot, problem, all, provider);
            // the code of the tasks this thread is about comes first: the story's, then those just named
            List<String> focus = new ArrayList<>(problem.refs);
            String last = problem.messages.isEmpty() ? "" : problem.messages.get(problem.messages.size() - 1).text;
            SelfTopicPrompts.named(new TopicGenSpec(last, null, null, null, null, null, provider, null,
                    PrivateDomains.ME, null), all).forEach(s -> focus.add(0, s.ref()));
            List<Section> first = chosen;
            FitPrompts.Reply reply = FitPrompts.parseReply(ask(provider, chosen, focus,
                    code -> FitPrompts.discussion(snapshot, problem, first, all, uiLanguage, false, code)), known);
            if (reply.readable() && !reply.need().isEmpty()) {
                chosen = with(all, chosen, reply.need());
                List<Section> second = chosen;
                List<String> wanted = new ArrayList<>(reply.need());
                wanted.addAll(focus);
                reply = FitPrompts.parseReply(ask(provider, chosen, wanted,
                        code -> FitPrompts.discussion(snapshot, problem, second, all, uiLanguage, true, code)), known);
            }
            if (!reply.readable() || reply.reply().isEmpty()) {
                throw new IllegalStateException("The assistant's reply could not be read. Send the message again.");
            }
            FitPrompts.Reply result = reply;
            update(id, fitCase -> fitCase.problem(problemId).ifPresent(p -> {
                p.messages.add(new Message(FitCases.AGENT, result.reply(), Instant.now().toString()));
                if (!result.story().isEmpty()) {
                    p.story = result.story();
                }
                if (!result.refs().isEmpty()) {
                    p.refs = new ArrayList<>(result.refs());
                }
                p.status = result.status();
                p.pending = false;
            }));
        } catch (Exception e) {
            log.warn("Fit reply in {}/{} failed: {}", id, problemId, e.getMessage());
            update(id, fitCase -> fitCase.problem(problemId).ifPresent(p -> {
                p.pending = false;
                p.error = String.valueOf(e.getMessage());
            }));
        }
    }

    /**
     * The sections a reply reads: what the mapping chose for the case, what this problem's story
     * rests on, the work tasks the candidate's last message names, and their own earlier answers
     * for this company. Refs are positions in the snapshot, so after the profile changed the
     * stored ones are dropped and the picker chooses again.
     */
    private List<Section> sectionsFor(Case fitCase, Problem problem, List<Section> all, String provider)
            throws IOException {
        Set<String> refs = new LinkedHashSet<>();
        if (SelfGapsCache.profileHash(profile.sections()).equals(fitCase.profileHash)) {
            refs.addAll(fitCase.pickedRefs);
            refs.addAll(problem.refs);
        } else {
            TopicGenSpec spec = new TopicGenSpec(FitPrompts.pickerQuestion(fitCase), null, null, null, null, null,
                    provider, null, PrivateDomains.ME, null);
            List<Section> picked = pick(spec, all, prompt -> ai.runForResult(provider, prompt, AiTask.ASSISTANT));
            String hash = SelfGapsCache.profileHash(profile.sections());
            update(fitCase.id, stored -> {
                stored.pickedRefs = picked.stream().map(Section::ref).collect(Collectors.toCollection(ArrayList::new));
                stored.profileHash = hash;
                stored.problems.forEach(p -> p.refs = new ArrayList<>());
            });
            picked.forEach(s -> refs.add(s.ref()));
        }
        String last = problem.messages.isEmpty() ? "" : problem.messages.get(problem.messages.size() - 1).text;
        SelfTopicPrompts.named(new TopicGenSpec(last, null, null, null, null, null, provider, null,
                PrivateDomains.ME, null), all).forEach(s -> refs.add(s.ref()));
        refs.addAll(SelfAnswers.refsFor(answers.all(), question(fitCase)));
        return all.stream().filter(s -> refs.contains(s.ref())).toList();
    }

    /** The candidate accepts the story as it stands; it becomes one of their recorded answers. */
    public Optional<Case> accept(String id, String problemId) throws IOException {
        synchronized (lock) {
            Optional<Case> found = cases.get(id);
            Optional<Problem> problem = found.flatMap(c -> c.problem(problemId));
            if (problem.isEmpty()) {
                return Optional.empty();
            }
            if (problem.get().pending) {
                throw new IllegalArgumentException("The assistant is still answering.");
            }
            String story = FitCases.clean(problem.get().story, SelfAnswers.MAX_ANSWER);
            if (story.isEmpty()) {
                throw new IllegalArgumentException("There is no story to accept yet.");
            }
            problem.get().status = FitCases.ACCEPTED;
            found.get().updatedAt = Instant.now().toString();
            cases.save(found.get());
            answers.save(question(found.get()), List.of(new SelfAnswers.Answer(
                    answerQuestion(found.get(), problem.get()), story, false, false, null, null)));
            return found;
        }
    }

    /** The gap question an accepted story is recorded under: one per company and problem. */
    static String answerQuestion(Case fitCase, Problem problem) {
        return FitCases.clean("My experience that answers " + fitCase.company + "'s problem: " + problem.title,
                SelfAnswers.MAX_QUESTION);
    }

    /** The candidate has nothing that fits: the lesson says so honestly. */
    public Optional<Case> noMatch(String id, String problemId) throws IOException {
        return settle(id, problemId, FitCases.NO_MATCH);
    }

    /** Back to discussion. */
    public Optional<Case> reopen(String id, String problemId) throws IOException {
        return settle(id, problemId, FitCases.OPEN);
    }

    private Optional<Case> settle(String id, String problemId, String status) throws IOException {
        synchronized (lock) {
            Optional<Case> found = cases.get(id);
            Optional<Problem> problem = found.flatMap(c -> c.problem(problemId));
            if (problem.isEmpty()) {
                return Optional.empty();
            }
            if (problem.get().pending) {
                throw new IllegalArgumentException("The assistant is still answering.");
            }
            // A story accepted before stays among the candidate's recorded answers: what they
            // confirmed they did is still true, whether or not it answers this problem.
            problem.get().status = status;
            found.get().updatedAt = Instant.now().toString();
            cases.save(found.get());
            return found;
        }
    }

    /** Why the lesson cannot be generated now, or empty. */
    public Optional<String> generateRefusal(Case fitCase) {
        if ("RUNNING".equals(fitCase.mapping)) {
            return Optional.of("The assistant is still going through the company's problems.");
        }
        if (fitCase.problems.stream().anyMatch(p -> p.pending)) {
            return Optional.of("The assistant is still answering in one of the discussions.");
        }
        if (generation.runningKeys().contains(SelfTopicGenerator.key())) {
            return Optional.of("Another topic about you is being generated. Wait until it finishes.");
        }
        return profile.problem();
    }

    /**
     * Generates the lesson from the case, or rebuilds it in place when it exists. Unsettled
     * threads are allowed — the contract writes them from the profile facts alone — so the
     * caller confirms that with the candidate first.
     */
    public GenerationTask generate(Case fitCase, String provider, List<String> languages) throws IOException {
        List<Section> all = allSections();
        Set<String> known = all.stream().map(Section::ref).collect(Collectors.toSet());
        Set<String> refs = new LinkedHashSet<>();
        if (SelfGapsCache.profileHash(profile.sections()).equals(fitCase.profileHash)) {
            refs.addAll(fitCase.pickedRefs);
            fitCase.problems.forEach(p -> refs.addAll(p.refs));
        }
        refs.retainAll(known);
        TopicGenSpec spec = new TopicGenSpec(question(fitCase), null, null, 3, null, null, provider(provider),
                languages, PrivateDomains.ME, fitCase.note);
        // with no usable refs the generator's own picker chooses, from the question
        return selfTopics.start(spec, new SelfTopicGenerator.Options(true, new ArrayList<>(refs), List.of(),
                hasTopic(fitCase) ? fitCase.topicId : null,
                new SelfTopicGenerator.Fit(fitCase.topicId, FitPrompts.lessonBlock(fitCase))));
    }

    public void delete(String id) throws IOException {
        synchronized (lock) {
            cases.delete(id);
        }
    }

    private List<Section> allSections() throws IOException {
        List<Section> sections = new ArrayList<>(profile.sections());
        sections.addAll(SelfAnswers.sections(answers.all()));
        return sections;
    }

    private static List<Section> pick(TopicGenSpec spec, List<Section> sections, UnaryOperator<String> ask) {
        List<Section> named = SelfTopicPrompts.named(spec, sections);
        try {
            return SelfTopicPrompts.picked(sections, ask.apply(SelfTopicPrompts.picker(spec, sections)), named);
        } catch (RuntimeException e) {
            log.warn("Profile section picker failed for a fit case: {}", e.getMessage());
            return SelfTopicPrompts.fallback(sections, named);
        }
    }

    /**
     * One strong read-only run that may read the code of the chosen work tasks: their repositories
     * are taken out of git for the run ({@link TaskCode}) and deleted after it. The tasks in
     * {@code focus} get their code first, since only {@link TaskCode#MAX_REPOS} fit.
     */
    private String ask(String provider, List<Section> chosen, List<String> focus,
                       Function<Map<Section, List<Path>>, String> prompt) {
        try (TaskCode.Snapshot code = TaskCode.take(codeOrder(chosen, focus), TaskCode.MAX_REPOS)) {
            return ai.runForResult(provider, prompt.apply(code.dirs()), AiTask.DISCUSS, code.readable());
        }
    }

    /** The work tasks among {@code chosen}: those in {@code focus} first, in its order, then the rest. */
    static List<Section> codeOrder(List<Section> chosen, List<String> focus) {
        List<Section> tasks = chosen.stream().filter(ProfileSnapshot::isWorkTask).toList();
        List<Section> ordered = new ArrayList<>();
        for (String ref : focus) {
            tasks.stream().filter(s -> s.ref().equals(ref) && !ordered.contains(s)).findFirst().ifPresent(ordered::add);
        }
        tasks.stream().filter(s -> !ordered.contains(s)).forEach(ordered::add);
        return ordered;
    }

    /** {@code chosen} plus the sections with {@code refs}, in profile order. */
    private static List<Section> with(List<Section> all, List<Section> chosen, List<String> refs) {
        Set<String> wanted = new HashSet<>(refs);
        chosen.forEach(s -> wanted.add(s.ref()));
        return all.stream().filter(s -> wanted.contains(s.ref())).toList();
    }

    private void update(String id, Consumer<Case> change) {
        synchronized (lock) {
            cases.get(id).ifPresent(fitCase -> {
                change.accept(fitCase);
                fitCase.updatedAt = Instant.now().toString();
                try {
                    cases.save(fitCase);
                } catch (IOException e) {
                    log.warn("Could not save the fit case {}: {}", id, e.getMessage());
                }
            });
        }
    }

    private static String provider(String provider) {
        return provider == null || provider.isBlank() ? "claude" : provider.trim().toLowerCase();
    }
}
