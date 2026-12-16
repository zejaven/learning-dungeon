package com.interviewlearning.me;

import com.interviewlearning.ai.AiCliService;
import com.interviewlearning.ai.AiTask;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.generation.AtomsPromptBuilder;
import com.interviewlearning.generation.DiagramRepair;
import com.interviewlearning.generation.GenerationService;
import com.interviewlearning.generation.GenerationTask;
import com.interviewlearning.generation.ModelStamp;
import com.interviewlearning.generation.NewTopicDirs;
import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.lang.ContentLanguages;
import com.interviewlearning.lesson.LessonGenerator;
import com.interviewlearning.me.ProfileSnapshot.Section;
import com.interviewlearning.progress.TopicProgressReset;
import com.interviewlearning.topics.PrivateDomains;
import com.interviewlearning.topics.TopicDtos.TopicDetail;
import com.interviewlearning.topics.TopicDtos.TopicSummary;
import com.interviewlearning.topics.TopicRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Generates a topic of the private {@code me} domain: an interview question
 * about the candidate, answered from their profile snapshot.
 *
 * <p>Unlike a technical topic it is a multi-step job, because it has to be able
 * to end WITHOUT a topic: when the profile lacks the facts for an honest answer,
 * the AI writes {@value #MISSING_FILE} instead, and the task ends as an error
 * carrying that list. A thin answer would be rehearsed and then said to an
 * interviewer, so "fill in your profile" is the better outcome.
 *
 * <p>Everything it writes goes to {@code topics-private/}, outside Git; a folder
 * the AI put under {@code topics/} by mistake is moved there before anything
 * else can see it. Nothing is committed. A lesson generation is started for the
 * new topic, so one ordered from outside the app arrives with its exercises.
 */
@Service
public class SelfTopicGenerator {

    private static final Logger log = LoggerFactory.getLogger(SelfTopicGenerator.class);

    /** In the private root: the AI's list of profile facts it could not find. Its presence means "no topic". */
    static final String MISSING_FILE = ".missing.md";

    private static final String ID_PREFIX = PrivateDomains.ME + "-";

    private final GenerationService generation;
    private final AiCliService ai;
    private final RepoPaths repoPaths;
    private final TopicRepository topics;
    private final ProfileSnapshot profile;
    private final ModelStamp modelStamp;
    private final LessonGenerator lessonGenerator;
    private final AtomsPromptBuilder atomsPrompts;
    private final SelfAnswers answers;
    private final TopicProgressReset progressReset;
    private final SelfGapsCache gapsCache;
    private final DiagramRepair diagrams;

    /** In the private root: where a topic being rebuilt waits until its replacement is ready. */
    static final String REBUILD_DIR = ".rebuild";

    /**
     * What the caller settled before the run.
     *
     * @param proceed    write the topic even where facts are missing (the candidate saw the gaps)
     * @param refs       the profile sections already chosen by the gaps step; empty = choose now
     * @param answerRefs the candidate's answers recorded for this question: always sent
     * @param replaceId  the existing topic to rebuild under the same id, or null
     */
    public record Options(boolean proceed, List<String> refs, List<String> answerRefs, String replaceId, Fit fit) {
        public static final Options PLAIN = new Options(false, List.of(), List.of(), null);

        public Options(boolean proceed, List<String> refs, List<String> answerRefs, String replaceId) {
            this(proceed, refs, answerRefs, replaceId, null);
        }
    }

    /**
     * A "company fit" topic ({@code FitService}): the same run, private folder, rebuild and
     * progress reset as any {@code me} topic, under its own contract and with the company's
     * research and the agreed stories in the prompt.
     *
     * @param topicId the id the topic must be created under
     * @param block   the prompt text between the metadata and the profile facts
     */
    public record Fit(String topicId, String block) {
        static final String CONTRACT = "add-fit-topic.md";
    }

    /**
     * The gaps step's answer: what to ask, and the sections it read (handed back to the generation).
     *
     * @param checkedAt the day of a stored check reused instead of asking the AI ({@link SelfGapsCache}),
     *                  or null for a check run now
     * @param stale     the stored check read a profile snapshot that has changed since
     */
    public record GapsView(List<SelfGaps.Gap> gaps, List<String> refs, boolean readable, String checkedAt,
                           boolean stale) {
    }

    public SelfTopicGenerator(GenerationService generation, AiCliService ai, RepoPaths repoPaths,
                              TopicRepository topics, ProfileSnapshot profile, ModelStamp modelStamp,
                              LessonGenerator lessonGenerator, AtomsPromptBuilder atomsPrompts,
                              SelfAnswers answers, TopicProgressReset progressReset, SelfGapsCache gapsCache,
                              DiagramRepair diagrams) {
        this.diagrams = diagrams;
        this.answers = answers;
        this.gapsCache = gapsCache;
        this.progressReset = progressReset;
        this.generation = generation;
        this.ai = ai;
        this.repoPaths = repoPaths;
        this.topics = topics;
        this.profile = profile;
        this.modelStamp = modelStamp;
        this.lessonGenerator = lessonGenerator;
        this.atomsPrompts = atomsPrompts;
    }

    public static String key() {
        return "add-topic:" + PrivateDomains.ME;
    }

    /** Why a generation cannot start (no profile snapshot, no question), or empty. */
    public Optional<String> refusal(TopicGenSpec spec) {
        if (spec.question() == null || spec.question().isBlank()) {
            return Optional.of("The question is empty.");
        }
        return profile.problem();
    }

    /** Why this topic cannot be rebuilt, or empty. */
    public Optional<String> rebuildRefusal(String replaceId) {
        if (replaceId == null) {
            return Optional.empty();
        }
        boolean ours = replaceId.matches("[a-z0-9][a-z0-9-]*") && replaceId.startsWith(ID_PREFIX)
                && Files.isDirectory(repoPaths.privateTopicsDir().resolve(replaceId));
        return ours ? Optional.empty() : Optional.of("There is no private me topic '" + replaceId + "' to rebuild.");
    }

    /** The profile snapshot plus what the candidate answered in earlier gap steps. */
    private List<Section> allSections(List<SelfAnswers.Answer> recorded) throws IOException {
        List<Section> sections = new ArrayList<>(profile.sections());
        sections.addAll(SelfAnswers.sections(recorded));
        return sections;
    }

    /**
     * The step before a generation: what the answer needs and the profile lacks.
     * Read-only and on the cheap model; nothing is written.
     *
     * @param uiLanguage the language to ask the candidate in
     * @param replaceId  the topic being rebuilt, or null
     * @param refresh    run the check even when one is stored for this question
     */
    public GapsView gaps(TopicGenSpec spec, String uiLanguage, String replaceId, boolean refresh) throws IOException {
        List<SelfAnswers.Answer> recorded = answers.all();
        List<Section> profileSections = profile.sections();
        String key = SelfGapsCache.key(spec.question(), spec.note(), replaceId, uiLanguage);
        String profileHash = SelfGapsCache.profileHash(profileSections);
        if (!refresh) {
            Optional<SelfGapsCache.Entry> stored = gapsCache.get(key);
            if (stored.isPresent()) {
                // The refs of this question's answers given since are added by the generation itself.
                SelfGapsCache.Entry e = stored.get();
                boolean stale = !e.profile().equals(profileHash);
                // Refs are positions in the profile ("W3" is the third task): once it changed they
                // may name other sections, so the generation picks again instead.
                return new GapsView(SelfGapsCache.unanswered(e.gaps(), recorded),
                        stale ? List.of() : e.refs(), true, e.at(), stale);
            }
        }
        String provider = provider(spec);
        List<Section> sections = new ArrayList<>(profileSections);
        sections.addAll(SelfAnswers.sections(recorded));
        UnaryOperator<String> ask = prompt -> ai.runForResult(provider, prompt, AiTask.ASSISTANT);
        List<Section> chosen = union(sections, pick(spec, sections, ask),
                SelfAnswers.refsFor(recorded, spec.question()));
        SelfGaps.Result found = SelfGaps.parse(
                ask.apply(SelfGaps.prompt(spec, chosen, uiLanguage, rebuildNotes(replaceId))));
        List<String> refs = chosen.stream().map(Section::ref).toList();
        if (found.readable()) {
            gapsCache.put(SelfGapsCache.entry(key, profileHash, found.gaps(), refs));
        }
        return new GapsView(found.gaps(), refs, found.readable(), null, false);
    }

    /** Records what the candidate answered in the gaps step of {@code question}. */
    public void saveAnswers(String question, List<SelfAnswers.Answer> given) throws IOException {
        answers.save(question, given);
    }

    /** The sections with {@code refs}, plus {@code base}, in profile order. */
    private static List<Section> union(List<Section> all, List<Section> base, List<String> refs) {
        Set<String> wanted = new HashSet<>(refs);
        base.forEach(s -> wanted.add(s.ref()));
        return all.stream().filter(s -> wanted.contains(s.ref())).toList();
    }

    /** The first section of the topic's explanation: the question and its other wordings. */
    private String rebuildNotes(String replaceId) {
        if (replaceId == null) {
            return "";
        }
        return topics.getTopic(replaceId)
                .map(t -> t.explanation().languages().stream().findFirst().map(t.explanation()::get).orElse(""))
                .map(SelfTopicGenerator::firstSection)
                .orElse("");
    }

    /** Markdown up to its second {@code ## } heading. */
    static String firstSection(String markdown) {
        String text = markdown == null ? "" : markdown.strip();
        int first = text.startsWith("## ") ? 0 : text.indexOf("\n## ");
        if (first < 0) {
            return "";
        }
        int next = text.indexOf("\n## ", first + 1);
        return (next < 0 ? text.substring(first) : text.substring(first, next)).strip();
    }

    /** Starts the generation, or returns the one already running for this domain. */
    public GenerationTask start(TopicGenSpec spec) {
        return start(spec, Options.PLAIN);
    }

    /** As {@link #start(TopicGenSpec)}, with what the gaps step settled. */
    public GenerationTask start(TopicGenSpec spec, Options options) {
        String provider = provider(spec);
        List<String> languages = ContentLanguages.normalize(spec.languages());
        AtomicReference<String> created = new AtomicReference<>();
        return generation.startJob(key(), provider, AiTask.GENERATE_TOPIC,
                steps -> {
                    String contract = Files.readString(repoPaths.promptsDir().resolve(
                            options.fit() == null ? "add-self-topic.md" : Fit.CONTRACT), StandardCharsets.UTF_8);
                    String model = ai.modelFor(provider, AiTask.GENERATE_TOPIC);
                    List<SelfAnswers.Answer> recorded = answers.all();
                    Options settled = new Options(options.proceed(), options.refs(),
                            SelfAnswers.refsFor(recorded, spec.question()), options.replaceId(), options.fit());
                    String id = run(spec, contract, provider, model, languages, allSections(recorded), steps,
                            // Read-only and on the cheap model: it only reads an outline.
                            prompt -> ai.runForResult(provider, prompt, AiTask.ASSISTANT), settled);
                    created.set(id);
                    // After run(): the topic is valid by then, and a repair that breaks it is rolled back.
                    Path dir = repoPaths.privateTopicsDir().resolve(id);
                    String checked = diagrams.run(List.of(dir), steps, () -> problems(dir, id).isEmpty());
                    return "Created topics-private/" + id + " (private: not committed to Git). " + checked;
                },
                () -> afterCreated(created.get(), provider, languages));
    }

    /** Records the real model id, then starts the lesson. The line goes into the task log. */
    private String afterCreated(String id, String provider, List<String> languages) {
        if (id == null) {
            return null;
        }
        modelStamp.apply(provider, AiTask.GENERATE_TOPIC,
                List.of(repoPaths.privateTopicsDir().resolve(id).resolve("topic.yaml")));
        try {
            TopicDetail topic = topics.getTopic(id).orElseThrow();
            lessonGenerator.start(id, provider, atomsPrompts.buildFull(topic, provider, 1, languages));
            return "Started generating the lesson for " + id + ".";
        } catch (RuntimeException e) {
            log.warn("Could not start the lesson for {}: {}", id, e.getMessage());
            return "The lesson was not started (" + e.getMessage() + "); generate it from the topic.";
        }
    }

    /**
     * The job itself, with the AI behind {@code steps} (the run that writes
     * files) and {@code ask} (a read-only question answered with text).
     *
     * @return the id of the topic created
     */
    String run(TopicGenSpec spec, String contract, String provider, String model, List<String> languages,
               List<Section> sections, GenerationService.Steps steps, UnaryOperator<String> ask)
            throws IOException {
        return run(spec, contract, provider, model, languages, sections, steps, ask, Options.PLAIN);
    }

    /**
     * As above, with {@code options}. A rebuild sets the current topic aside
     * first and puts it back on every way out that is not a finished topic of
     * the same id, so a failed rebuild costs nothing.
     */
    String run(TopicGenSpec spec, String contract, String provider, String model, List<String> languages,
               List<Section> sections, GenerationService.Steps steps, UnaryOperator<String> ask,
               Options options) throws IOException {
        Path privateRoot = repoPaths.privateTopicsDir();
        Files.createDirectories(privateRoot);
        restoreLeftovers(privateRoot);
        String replaceId = options.replaceId();
        if (replaceId == null) {
            String id = write(spec, contract, provider, model, languages, sections, steps, ask, options, "");
            stampCatalogId(id, catalogId(spec.catalogId()));
            return id;
        }
        Optional<String> refusal = rebuildRefusal(replaceId);
        if (refusal.isPresent()) {
            throw new IllegalStateException(refusal.get());
        }
        String notes = rebuildNotes(replaceId); // read before the folder moves
        // The rebuilt topic answers the same catalogue question, so it keeps its place in the tree.
        String catalogId = catalogId(spec.catalogId() != null ? spec.catalogId()
                : topics.listTopics().stream().filter(t -> t.id().equals(replaceId))
                        .map(TopicSummary::catalogId).findFirst().orElse(null));
        Path current = privateRoot.resolve(replaceId);
        Path backup = privateRoot.resolve(REBUILD_DIR).resolve(replaceId);
        Files.createDirectories(backup.getParent());
        Files.move(current, backup, StandardCopyOption.ATOMIC_MOVE);
        steps.say("Rebuilding " + replaceId + "; the current version is kept until the new one is ready.");
        try {
            String id = write(spec, contract, provider, model, languages, sections, steps, ask, options, notes);
            if (!id.equals(replaceId)) {
                deleteRecursively(privateRoot.resolve(id));
                throw new IllegalStateException("The AI created " + id + " instead of rebuilding "
                        + replaceId + "; the topic was left as it was.");
            }
            stampCatalogId(id, catalogId);
            // A new answer and a new lesson: what was passed against the old ones does not
            // carry over. Inside the try, so a failed reset puts the old topic back with its
            // progress (the reset is one transaction, all or nothing).
            progressReset.forget(id);
            steps.say("Progress of the previous version was reset: lesson, review and Boss Fight.");
            deleteRecursively(backup);
            deleteIfEmpty(backup.getParent());
            return id;
        } catch (IOException | RuntimeException e) {
            if (Files.isDirectory(backup)) {
                if (Files.exists(current)) {
                    deleteRecursively(current);
                }
                Files.move(backup, current, StandardCopyOption.ATOMIC_MOVE);
                deleteIfEmpty(backup.getParent());
            }
            throw e;
        }
    }

    /** A catalogue entry id fit to be written into YAML as it is, or null. */
    static String catalogId(String id) {
        return id != null && id.matches("[a-z0-9][a-z0-9-]{0,80}") ? id : null;
    }

    /**
     * Links the topic to the catalogue question it answers ({@code catalogId} in topic.yaml),
     * set here rather than asked of the AI: a lost link leaves the question in the tree with no
     * topic, and the Job Search App waiting for a topic that exists.
     */
    private void stampCatalogId(String id, String catalogId) throws IOException {
        if (catalogId == null) {
            return;
        }
        Path yaml = repoPaths.privateTopicsDir().resolve(id).resolve("topic.yaml");
        String text = Files.readString(yaml, StandardCharsets.UTF_8).replaceAll("(?m)^catalogId:.*(\\R|$)", "");
        if (!text.isEmpty() && !text.endsWith("\n")) {
            text += "\n";
        }
        Files.writeString(yaml, text + "catalogId: " + catalogId + "\n", StandardCharsets.UTF_8);
    }

    /** Puts back a topic a killed rebuild left set aside. Only one me run exists at a time, so any is stale. */
    private static void restoreLeftovers(Path privateRoot) throws IOException {
        Path dir = privateRoot.resolve(REBUILD_DIR);
        if (!Files.isDirectory(dir)) {
            return;
        }
        for (String name : names(dir)) {
            Path target = privateRoot.resolve(name);
            if (Files.exists(target)) {
                deleteRecursively(dir.resolve(name));
            } else {
                Files.move(dir.resolve(name), target, StandardCopyOption.ATOMIC_MOVE);
            }
        }
        deleteIfEmpty(dir);
    }

    private static void deleteIfEmpty(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            if (s.findAny().isPresent()) {
                return;
            }
        }
        Files.deleteIfExists(dir);
    }

    private String write(TopicGenSpec spec, String contract, String provider, String model,
                         List<String> languages, List<Section> sections, GenerationService.Steps steps,
                         UnaryOperator<String> ask, Options options, String rebuildNotes) throws IOException {
        List<Section> base;
        if (options.refs().isEmpty()) {
            steps.say("Choosing the profile sections this question needs...");
            base = pick(spec, sections, ask);
        } else {
            base = List.of(); // chosen by the gaps step
        }
        List<String> refs = new ArrayList<>(options.refs());
        refs.addAll(options.answerRefs());
        List<Section> chosen = union(sections, base, refs);
        if (chosen.isEmpty()) {
            chosen = SelfTopicPrompts.withoutWorkTasks(sections);
        }
        steps.say("Using " + chosen.size() + " of " + sections.size() + " profile sections: "
                + SelfTopicPrompts.refs(chosen) + ".");

        Path privateRoot = repoPaths.privateTopicsDir();
        Path missing = privateRoot.resolve(MISSING_FILE);
        Files.deleteIfExists(missing); // a leftover of a killed run must not stop this one
        // A company run may be writing into the same root: its folders are not this run's.
        NewTopicDirs added = NewTopicDirs.snapshot(privateRoot, key(), () -> List.of(),
                name -> PrivateDomains.mayBelongTo(PrivateDomains.ME, name));
        Set<String> publicBefore = names(repoPaths.topicsDir());

        boolean ok = steps.ai(SelfTopicPrompts.topic(contract, spec, provider, model, languages,
                existingTopics(), chosen,
                new SelfTopicPrompts.Mode(options.proceed(), options.replaceId(), rebuildNotes,
                        options.fit() == null ? "" : options.fit().block())));
        // First of all: nothing of this run may stay where Git can see it.
        rescueMisplaced(publicBefore, steps);

        if (steps.cancelled()) {
            discard(added, missing);
            throw new IllegalStateException("Stopped; nothing was created.");
        }
        if (Files.isRegularFile(missing)) {
            String list = Files.readString(missing, StandardCharsets.UTF_8).strip();
            discard(added, missing);
            throw new IllegalStateException("No topic was created: the profile lacks facts this answer "
                    + "needs. Add them in the Job Search App, export the profile again, then generate "
                    + "once more:\n" + list);
        }
        if (!ok) {
            discard(added, missing);
            throw new IllegalStateException("The AI run failed; nothing was created.");
        }
        Set<String> created = added.added().orElse(Set.of());
        if (created.size() != 1) {
            discard(added, missing);
            throw new IllegalStateException(created.isEmpty()
                    ? "The AI finished without creating a topic or saying which facts are missing."
                    : "The AI created " + created.size() + " topics instead of one (" + created
                            + "); all were discarded.");
        }
        String id = created.iterator().next();
        List<String> problems = problems(privateRoot.resolve(id), id);
        if (options.fit() != null && !id.equals(options.fit().topicId())) {
            // the case finds its lesson by this id; under another one it would be lost to it
            problems.add("the topic must be created as " + options.fit().topicId());
        }
        if (!problems.isEmpty()) {
            discard(added, missing);
            throw new IllegalStateException("The generated topic was discarded, it breaks the contract: "
                    + String.join("; ", problems));
        }
        return id;
    }

    /** The picker's choice, the work tasks the question or its note names first, whatever the picker said. */
    private List<Section> pick(TopicGenSpec spec, List<Section> sections, UnaryOperator<String> ask) {
        List<Section> named = SelfTopicPrompts.named(spec, sections);
        try {
            return SelfTopicPrompts.picked(sections, ask.apply(SelfTopicPrompts.picker(spec, sections)), named);
        } catch (RuntimeException e) {
            log.warn("Profile section picker failed, sending the whole profile: {}", e.getMessage());
            return SelfTopicPrompts.fallback(sections, named);
        }
    }

    /**
     * Moves a {@code me} topic the AI created under {@code topics/} into the
     * private root. Only folders that are recognisably this run's are touched:
     * a technical topic generation may be adding its own folder at the same time.
     */
    private void rescueMisplaced(Set<String> publicBefore, GenerationService.Steps steps) throws IOException {
        Set<String> now = names(repoPaths.topicsDir());
        now.removeAll(publicBefore);
        for (String name : now) {
            if (!name.startsWith(ID_PREFIX)) {
                continue;
            }
            Path target = repoPaths.privateTopicsDir().resolve(name);
            if (Files.exists(target)) {
                deleteRecursively(repoPaths.topicsDir().resolve(name));
            } else {
                Files.move(repoPaths.topicsDir().resolve(name), target, StandardCopyOption.ATOMIC_MOVE);
            }
            steps.say("The AI wrote " + name + " into topics/; moved it to topics-private/.");
        }
    }

    private static void discard(NewTopicDirs added, Path missing) throws IOException {
        added.deleteAdded();
        Files.deleteIfExists(missing);
    }

    /**
     * The minimum a private topic must satisfy to be usable. The contract tests
     * cannot do this: they walk the public root only.
     */
    private List<String> problems(Path dir, String id) {
        List<String> problems = new ArrayList<>();
        if (!id.startsWith(ID_PREFIX)) {
            problems.add("the folder name must start with " + ID_PREFIX);
        }
        Optional<TopicDetail> loaded = topics.getTopic(id);
        if (loaded.isEmpty()) {
            problems.add("topic.yaml is missing or unreadable");
            return problems;
        }
        TopicDetail topic = loaded.get();
        if (!id.equals(topic.id())) {
            problems.add("topic.yaml id '" + topic.id() + "' must equal the folder name");
        }
        if (!PrivateDomains.ME.equals(topic.domainId())) {
            problems.add("domainId must be " + PrivateDomains.ME);
        }
        if (!"theory".equals(topic.mode())) {
            problems.add("mode must be theory");
        }
        if (topic.languages().isEmpty()) {
            problems.add("languages is empty");
        }
        for (String lang : topic.languages()) {
            String text = topic.explanation().get(lang);
            if (text == null || text.isBlank()) {
                problems.add("explanation." + lang + ".md is missing or empty");
            }
        }
        if (topic.bossFight().isEmpty()) {
            problems.add("quiz.yaml has no bossFight questions");
        }
        return problems;
    }

    /** Id to title of the me topics that exist, so the AI does not answer a question twice. */
    private Map<String, String> existingTopics() {
        Map<String, String> existing = new LinkedHashMap<>();
        for (TopicSummary t : topics.listTopics()) {
            if (PrivateDomains.ME.equals(t.domainId())) {
                existing.put(t.id(), t.title().label(ContentLanguages.defaultLanguage()));
            }
        }
        return existing;
    }

    private static String provider(TopicGenSpec spec) {
        return spec.provider() == null || spec.provider().isBlank()
                ? "claude" : spec.provider().trim().toLowerCase();
    }

    private static Set<String> names(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return new HashSet<>();
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .collect(Collectors.toCollection(HashSet::new));
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }
}
