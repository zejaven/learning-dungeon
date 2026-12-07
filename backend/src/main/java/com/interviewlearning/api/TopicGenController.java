package com.interviewlearning.api;

import com.interviewlearning.cheatsheet.CheatSheetGenerator;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.generation.GenerationService;
import com.interviewlearning.generation.GenerationTask;
import com.interviewlearning.generation.GitAutoCommit;
import com.interviewlearning.generation.ModelStamp;
import com.interviewlearning.generation.NewTopicDirs;
import com.interviewlearning.generation.TopicRun;
import com.interviewlearning.generation.TopicPromptBuilder;
import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.me.SelfAnswers;
import com.interviewlearning.me.SelfTopicGenerator;
import com.interviewlearning.company.CompanyTopicGenerator;
import com.interviewlearning.topics.PrivateDomains;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Streams a selected AI coding-agent run that creates a new topic plugin from a pasted
 * interview question. The strict contract lives in prompts/add-topic.md; the
 * question is appended. File-editing permissions are granted because the run
 * must scaffold topics/&lt;id&gt;/ on the local machine.
 */
@RestController
@RequestMapping("/api/topics")
public class TopicGenController {

    private final GenerationService generation;
    private final TopicPromptBuilder prompts;
    private final RepoPaths repoPaths;
    private final GitAutoCommit autoCommit;
    private final ModelStamp modelStamp;
    private final SelfTopicGenerator selfTopics;
    private final CompanyTopicGenerator companyTopics;
    private final CheatSheetGenerator cheatSheets;
    private final TopicRun topicRun;

    public TopicGenController(GenerationService generation, TopicPromptBuilder prompts, RepoPaths repoPaths,
                              GitAutoCommit autoCommit, ModelStamp modelStamp, SelfTopicGenerator selfTopics,
                              CompanyTopicGenerator companyTopics, CheatSheetGenerator cheatSheets,
                              TopicRun topicRun) {
        this.topicRun = topicRun;
        this.cheatSheets = cheatSheets;
        this.selfTopics = selfTopics;
        this.companyTopics = companyTopics;
        this.modelStamp = modelStamp;
        this.generation = generation;
        this.prompts = prompts;
        this.repoPaths = repoPaths;
        this.autoCommit = autoCommit;
    }

    /**
     * @param question   the interview question to turn into a topic
     * @param catalogId  the originating catalog question id (when generated from a
     *                   tree question); null/blank for a free-form "Add topic"
     * @param categoryId the catalog category id to use; when blank, the selected AI decides
     * @param difficulty 1-3 to use; when null/0, the selected AI decides
     * @param languages  content languages to generate; null/empty = every registered one
     * @param domainId   subject area the topic belongs to; null/blank = java
     * @param note       optional note for the AI: a focus, things to skip
     * @param proceed        {@code me} only: write the topic even where the profile lacks facts
     *                       (the candidate went through the gaps step); null/false = stop instead
     * @param answers        {@code me} only: what the candidate answered in the gaps step
     * @param profileRefs    {@code me} only: the profile sections the gaps step chose
     * @param replaceTopicId {@code me} only: rebuild this existing topic under the same id
     */
    public record GenerateRequest(String question, String catalogId, String categoryId,
                                  Integer difficulty, String style, String styleName, String provider,
                                  List<String> languages, String domainId, String note,
                                  Boolean proceed, List<SelfAnswers.Answer> answers,
                                  List<String> profileRefs, String replaceTopicId) {
    }

    /**
     * What the gaps step needs: the question as for a generation, and the language to ask in.
     * {@code refresh} runs the check again instead of reusing the one stored for this question.
     */
    public record GapsRequest(String question, String note, String provider, List<String> languages,
                              String uiLanguage, String replaceTopicId, Boolean refresh) {
    }

    /**
     * The step before a {@code me} generation: which facts the answer needs and
     * the profile lacks, some with a likely answer to confirm. Synchronous (two
     * read-only runs on the cheap model); nothing is created.
     */
    @PostMapping("/generate/me/gaps")
    public ResponseEntity<?> selfGaps(@RequestBody GapsRequest request) {
        TopicGenSpec spec = new TopicGenSpec(request.question(), null, null, null, null, null,
                request.provider(), request.languages(), PrivateDomains.ME, request.note());
        String replaceId = blankToNull(request.replaceTopicId());
        // Busy is checked here too: answers typed in the dialog would otherwise be refused at the end.
        Optional<String> refusal = busy(SelfTopicGenerator.key())
                .or(() -> selfTopics.refusal(spec))
                .or(() -> selfTopics.rebuildRefusal(replaceId));
        if (refusal.isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", refusal.get()));
        }
        try {
            return ResponseEntity.ok(selfTopics.gaps(spec, request.uiLanguage(), replaceId,
                    Boolean.TRUE.equals(request.refresh())));
        } catch (IOException | RuntimeException e) {
            return ResponseEntity.internalServerError().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    /**
     * A private domain has one generation key, so a second order would join the run of
     * ANOTHER question (or company): its question, note and answers would be dropped
     * while the caller is told it started. It is refused instead, before anything of it
     * is saved; the caller orders it again once {@code /generate/active} no longer lists
     * the key.
     */
    private Optional<String> busy(String key) {
        return generation.runningKeys().contains(key)
                ? Optional.of("Another topic of this domain is being generated (" + key + "). Wait until it "
                        + "finishes, then order this one again.")
                : Optional.empty();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /**
     * Starts a generation (or reuses the one already running for this key) and
     * returns its task id. The client then attaches to {@code /generate/{id}/events}.
     */
    @PostMapping("/generate")
    public ResponseEntity<Map<String, String>> generate(@RequestBody GenerateRequest request) {
        String domainId = request.domainId() == null || request.domainId().isBlank()
                ? "java" : request.domainId().trim();
        if (PrivateDomains.ME.equals(domainId)) {
            return generateSelfTopic(request);
        }
        if (PrivateDomains.COMPANY.equals(domainId)) {
            return generateCompanyTopic(request);
        }
        // Per-domain key: with the button on every domain, two "add topic" runs
        // must not attach to each other in startOrGet.
        String key = (request.catalogId() != null && !request.catalogId().isBlank())
                ? "catalog:" + request.catalogId().trim()
                : "add-topic:" + domainId;
        String prompt = prompts.build(new TopicGenSpec(request.question(), request.catalogId(),
                request.categoryId(), request.difficulty(), request.style(), request.styleName(),
                request.provider(), request.languages(), domainId, request.note()));
        NewTopicDirs dirs = NewTopicDirs.snapshot(repoPaths.topicsDir(), key, generation::runningKeys);
        Supplier<String> commit = modelStamp.afterTopicRun(dirs, request.provider(), autoCommit.afterTopicRun(dirs));
        GenerationTask task = topicRun.start(key, request.provider(), prompt, dirs,
                () -> {
                    // The cheat sheet comes with the theory: its run starts once the topic is committed.
                    String committed = commit.get();
                    String cheat = dirs.added()
                            .map(ids -> cheatSheets.startForNewTopics(ids, request.provider(), request.languages()))
                            .orElse(null);
                    return committed == null ? cheat : cheat == null ? committed : committed + "\n" + cheat;
                });
        return ResponseEntity.ok(ref(task));
    }

    /**
     * A topic about the candidate: its own prompt, its own (private) folder, and
     * a run that may end with "fill in your profile" instead of a topic. Same
     * request and same task events as any other topic, so it can be ordered from
     * outside the app with {@code domainId: me}, {@code question} and {@code note}.
     */
    private ResponseEntity<Map<String, String>> generateSelfTopic(GenerateRequest request) {
        // catalogId: a hand-added me question (e.g. from the Job Search App) the topic answers
        TopicGenSpec spec = new TopicGenSpec(request.question(), request.catalogId(), request.categoryId(),
                request.difficulty(), null, null, request.provider(), request.languages(),
                PrivateDomains.ME, request.note());
        String replaceId = blankToNull(request.replaceTopicId());
        Optional<String> refusal = busy(SelfTopicGenerator.key())
                .or(() -> selfTopics.refusal(spec))
                .or(() -> selfTopics.rebuildRefusal(replaceId));
        if (refusal.isPresent()) {
            // The body, not just the status: the client shows this text as the reason.
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", refusal.get()));
        }
        if (request.answers() != null && !request.answers().isEmpty()) {
            try {
                selfTopics.saveAnswers(request.question(), request.answers());
            } catch (IOException e) {
                return ResponseEntity.internalServerError()
                        .body(Map.of("error", "Could not save the answers: " + e.getMessage()));
            }
        }
        return ResponseEntity.ok(ref(selfTopics.start(spec, new SelfTopicGenerator.Options(
                Boolean.TRUE.equals(request.proceed()),
                request.profileRefs() == null ? List.of() : request.profileRefs(), List.of(), replaceId))));
    }

    /**
     * A topic about an employer, written only from the brief in {@code note}
     * ({@code question} is the company's name). Private like {@code me}, and
     * ordered from outside the app the same way, with {@code domainId: company}.
     */
    private ResponseEntity<Map<String, String>> generateCompanyTopic(GenerateRequest request) {
        // categoryId company-former-employers: a company the candidate worked at (its own contract)
        TopicGenSpec spec = new TopicGenSpec(request.question(), null, request.categoryId(), null, null, null,
                request.provider(), request.languages(), PrivateDomains.COMPANY, request.note());
        Optional<String> refusal = busy(CompanyTopicGenerator.key()).or(() -> companyTopics.refusal(spec));
        if (refusal.isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", refusal.get()));
        }
        return ResponseEntity.ok(ref(companyTopics.start(spec)));
    }

    private static Map<String, String> ref(GenerationTask task) {
        return Map.of("taskId", task.id(), "key", task.key(), "status", task.status());
    }

    /** Attaches to a task's event stream, replaying its history first. */
    @GetMapping(value = "/generate/{taskId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable String taskId) {
        GenerationTask task = generation.byId(taskId);
        if (task == null) {
            // Unknown task (e.g. cleared by a backend restart): emit a clean error
            // status and complete, rather than a 500.
            SseEmitter emitter = new SseEmitter();
            try {
                emitter.send(SseEmitter.event().name("status")
                        .data("{\"status\":\"error\",\"message\":\"No such generation task.\"}"));
            } catch (IOException ignored) {
                // client already gone
            }
            emitter.complete();
            return emitter;
        }
        return task.attach(30 * 60 * 1000L);
    }

    /**
     * Stops a running generation of any kind (topic, lesson, code tasks): its
     * CLI run is killed and what it had half-written is undone.
     */
    @PostMapping("/generate/{taskId}/cancel")
    public Map<String, Boolean> cancel(@PathVariable String taskId) {
        return Map.of("cancelled", generation.cancel(taskId));
    }

    /**
     * The private domains this build can generate. Another app asks this before
     * ordering a private topic: a build that does not know the domain would run
     * the generic "add topic" for it and write the topic into the PUBLIC root.
     */
    @GetMapping("/generate/private-domains")
    public List<String> privateDomains() {
        return PrivateDomains.all();
    }

    /** Tasks still running, so the frontend can reattach after a reload. */
    @GetMapping("/generate/active")
    public List<Map<String, String>> active() {
        return generation.running();
    }
}
