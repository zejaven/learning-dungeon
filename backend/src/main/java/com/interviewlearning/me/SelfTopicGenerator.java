package com.interviewlearning.me;

import com.interviewlearning.ai.AiCliService;
import com.interviewlearning.ai.AiTask;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.generation.AtomsPromptBuilder;
import com.interviewlearning.generation.GenerationService;
import com.interviewlearning.generation.GenerationTask;
import com.interviewlearning.generation.ModelStamp;
import com.interviewlearning.generation.NewTopicDirs;
import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.lang.ContentLanguages;
import com.interviewlearning.lesson.LessonGenerator;
import com.interviewlearning.me.ProfileSnapshot.Section;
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

    public SelfTopicGenerator(GenerationService generation, AiCliService ai, RepoPaths repoPaths,
                              TopicRepository topics, ProfileSnapshot profile, ModelStamp modelStamp,
                              LessonGenerator lessonGenerator, AtomsPromptBuilder atomsPrompts) {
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

    /** Starts the generation, or returns the one already running for this domain. */
    public GenerationTask start(TopicGenSpec spec) {
        String provider = provider(spec);
        List<String> languages = ContentLanguages.normalize(spec.languages());
        AtomicReference<String> created = new AtomicReference<>();
        return generation.startJob(key(), provider, AiTask.GENERATE_TOPIC,
                steps -> {
                    String contract = Files.readString(
                            repoPaths.promptsDir().resolve("add-self-topic.md"), StandardCharsets.UTF_8);
                    String model = ai.modelFor(provider, AiTask.GENERATE_TOPIC);
                    String id = run(spec, contract, provider, model, languages, profile.sections(), steps,
                            // Read-only and on the cheap model: it only reads an outline.
                            prompt -> ai.runForResult(provider, prompt, AiTask.ASSISTANT));
                    created.set(id);
                    return "Created topics-private/" + id + " (private: not committed to Git).";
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
        steps.say("Choosing the profile sections this question needs...");
        List<Section> chosen = pick(spec, sections, ask);
        steps.say("Using " + chosen.size() + " of " + sections.size() + " profile sections: "
                + SelfTopicPrompts.refs(chosen) + ".");

        Path privateRoot = repoPaths.privateTopicsDir();
        Files.createDirectories(privateRoot);
        Path missing = privateRoot.resolve(MISSING_FILE);
        Files.deleteIfExists(missing); // a leftover of a killed run must not stop this one
        NewTopicDirs added = NewTopicDirs.snapshot(privateRoot, key(), () -> List.of());
        Set<String> publicBefore = names(repoPaths.topicsDir());

        boolean ok = steps.ai(SelfTopicPrompts.topic(contract, spec, provider, model, languages,
                existingTopics(), chosen));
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
        if (!problems.isEmpty()) {
            discard(added, missing);
            throw new IllegalStateException("The generated topic was discarded, it breaks the contract: "
                    + String.join("; ", problems));
        }
        return id;
    }

    private List<Section> pick(TopicGenSpec spec, List<Section> sections, UnaryOperator<String> ask) {
        try {
            return SelfTopicPrompts.picked(sections, ask.apply(SelfTopicPrompts.picker(spec, sections)));
        } catch (RuntimeException e) {
            log.warn("Profile section picker failed, sending the whole profile: {}", e.getMessage());
            return SelfTopicPrompts.withoutWorkTasks(sections);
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
