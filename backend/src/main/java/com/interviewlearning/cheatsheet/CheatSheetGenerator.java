package com.interviewlearning.cheatsheet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.ai.AiTask;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.generation.GenerationService;
import com.interviewlearning.generation.GenerationTask;
import com.interviewlearning.generation.GitAutoCommit;
import com.interviewlearning.lang.ContentLanguages;
import com.interviewlearning.topics.PrivateDomains;
import com.interviewlearning.topics.TopicDtos.TopicDetail;
import com.interviewlearning.topics.TopicRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes a topic's cheat sheet ({@code cheatsheet.<lang>.md}) from its main
 * explanation: a two-to-three-minute read to go over right before an
 * interview. A {@link GenerationService#startJob} keyed {@code cheat:<id>}:
 * the AI writes the files, {@link CheatSheetText#problems} checks them, a
 * failure gets one repair round, and each kept sheet is stamped with the hash
 * of the explanation it was made from, so the page can say when that changed.
 * A stopped or failed run puts back the sheets the topic had.
 *
 * <p>Private topics get none: their sheet is cut out of the explanation
 * ({@link CheatSheetRepository}), and a run here would take nothing from the
 * one generation key their domain has, but would write a file next to a
 * profile-based answer for no gain.
 */
@Service
public class CheatSheetGenerator {

    private static final Logger log = LoggerFactory.getLogger(CheatSheetGenerator.class);

    private final GenerationService generation;
    private final RepoPaths repoPaths;
    private final TopicRepository topics;
    private final GitAutoCommit autoCommit;
    private final ObjectMapper mapper;

    public CheatSheetGenerator(GenerationService generation, RepoPaths repoPaths, TopicRepository topics,
                               GitAutoCommit autoCommit, ObjectMapper mapper) {
        this.generation = generation;
        this.repoPaths = repoPaths;
        this.topics = topics;
        this.autoCommit = autoCommit;
        this.mapper = mapper;
    }

    public static String key(String topicId) {
        return "cheat:" + topicId;
    }

    /** Why this topic gets no generated sheet, or null when it may. */
    public String refusal(TopicDetail topic) {
        if (PrivateDomains.isPrivate(topic.domainId())) {
            return "A topic of the " + topic.domainId() + " domain has no generated cheat sheet: it shows "
                    + "its short answer and key facts instead.";
        }
        if (topic.explanation().languages().isEmpty()) {
            return "The topic has no explanation to make a cheat sheet from.";
        }
        return null;
    }

    /**
     * Starts (or returns the running) generation.
     *
     * @param languages requested languages; null/empty = all; narrowed to the ones the
     *                  topic has an explanation in
     */
    public GenerationTask start(TopicDetail topic, String provider, String comment, List<String> languages)
            throws IOException {
        List<String> langs = ContentLanguages.effective(topic.languages(), languages).stream()
                .filter(topic.explanation()::has)
                .toList();
        if (langs.isEmpty()) {
            langs = topic.explanation().languages();
        }
        Path dir = repoPaths.topicDir(topic.id());
        Map<String, Path> outputs = new LinkedHashMap<>();
        langs.forEach(lang -> outputs.put(lang, dir.resolve(CheatSheetText.fileName(lang))));
        String contract = Files.readString(repoPaths.promptsDir().resolve("generate-cheatsheet.md"),
                StandardCharsets.UTF_8);
        String prompt = CheatSheetPrompt.build(contract, topic, langs, lessonOutline(dir, langs.get(0)),
                comment, outputs);
        return generation.startJob(key(topic.id()), provider, AiTask.GENERATE_CHEATSHEET,
                steps -> run(topic, outputs, prompt, steps),
                () -> autoCommit.commitPaths("cheat sheet for " + topic.id(),
                        outputs.values().toArray(Path[]::new)));
    }

    /**
     * Starts a sheet for each new topic a topic run created, one after another
     * in the job pool (each its own key); a topic that already has one, or is
     * private, is skipped. The line goes into the topic run's log.
     */
    public String startForNewTopics(Collection<String> ids, String provider, List<String> languages) {
        String chosen = provider == null || provider.isBlank() ? "claude" : provider.trim().toLowerCase();
        StringBuilder started = new StringBuilder();
        for (String id : ids) {
            try {
                TopicDetail topic = topics.getTopic(id).orElse(null);
                if (topic == null || refusal(topic) != null || topic.hasCheatSheet()) {
                    continue;
                }
                start(topic, chosen, "", languages);
                started.append(started.isEmpty() ? "" : ", ").append(id);
            } catch (IOException | RuntimeException e) {
                log.warn("Could not start the cheat sheet of {}: {}", id, e.getMessage());
            }
        }
        return started.isEmpty() ? null : "Started the cheat sheet of " + started + ".";
    }

    String run(TopicDetail topic, Map<String, Path> outputs, String prompt, GenerationService.Steps steps)
            throws IOException {
        Map<String, byte[]> originals = new HashMap<>();
        for (Map.Entry<String, Path> e : outputs.entrySet()) {
            if (Files.isRegularFile(e.getValue())) {
                originals.put(e.getKey(), Files.readAllBytes(e.getValue()));
            }
        }
        try {
            if (!steps.ai(prompt)) {
                throw new IllegalStateException(steps.cancelled() ? "Stopped." : "The AI run failed.");
            }
            Map<String, List<String>> problems = check(outputs);
            if (!problems.isEmpty()) {
                steps.say("The sheet does not pass the check (" + problems + "). Asking the AI to fix it...");
                if (!steps.ai(CheatSheetPrompt.repair(problems, outputs))) {
                    throw new IllegalStateException(steps.cancelled() ? "Stopped." : "The repair run failed.");
                }
                problems = check(outputs);
                if (!problems.isEmpty()) {
                    throw new IllegalStateException("The cheat sheet still does not pass the check: " + problems);
                }
            }
            if (steps.cancelled()) {
                throw new IllegalStateException("Stopped.");
            }
            int words = 0;
            for (Map.Entry<String, Path> e : outputs.entrySet()) {
                String text = Files.readString(e.getValue(), StandardCharsets.UTF_8);
                String hash = CheatSheetText.sourceHash(topic.explanation().get(e.getKey()));
                Files.writeString(e.getValue(), CheatSheetText.stamp(text, hash), StandardCharsets.UTF_8);
                words = Math.max(words, CheatSheetText.body(text).strip().split("\\s+").length);
            }
            return "Cheat sheet written (" + String.join(", ", outputs.keySet()) + "), about " + words + " words.";
        } catch (IOException | RuntimeException e) {
            restore(outputs, originals);
            throw e;
        }
    }

    /** The problems per language; a language with none is left out. */
    private static Map<String, List<String>> check(Map<String, Path> outputs) throws IOException {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, Path> e : outputs.entrySet()) {
            List<String> problems = Files.isRegularFile(e.getValue())
                    ? CheatSheetText.problems(CheatSheetText.body(
                            Files.readString(e.getValue(), StandardCharsets.UTF_8)))
                    : List.of("the file was not written");
            if (!problems.isEmpty()) {
                out.put(e.getKey(), problems);
            }
        }
        return out;
    }

    private static void restore(Map<String, Path> outputs, Map<String, byte[]> originals) {
        outputs.forEach((lang, path) -> {
            try {
                if (originals.containsKey(lang)) {
                    Files.write(path, originals.get(lang));
                } else {
                    Files.deleteIfExists(path);
                }
            } catch (IOException e) {
                log.warn("Could not restore {}: {}", path, e.getMessage());
            }
        });
    }

    /** The lesson's atoms as "title — summary" lines, or null when the topic has no lesson. */
    private String lessonOutline(Path dir, String lang) {
        Path file = dir.resolve("learning-atoms.json");
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            JsonNode root = mapper.readTree(file.toFile());
            return root == null ? null : CheatSheetText.fromAtoms(root, lang);
        } catch (IOException e) {
            return null;
        }
    }
}
