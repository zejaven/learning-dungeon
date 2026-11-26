package com.interviewlearning.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.ai.AiCliService;
import com.interviewlearning.ai.AiTask;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.lang.ContentLanguages;
import com.interviewlearning.questions.QuestionRepository;
import com.interviewlearning.questions.QuestionRepository.ManualQuestion;
import com.interviewlearning.topics.PrivateDomains;
import com.interviewlearning.topics.TopicDtos.Localized;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Hand-added catalog questions. On add, the AI classifies the question into an
 * existing or new category, rates its difficulty and produces a bilingual
 * version. The selected AI provider writes the JSON to a file (not stdout) so Cyrillic isn't
 * mangled by the Windows console encoding.
 */
@RestController
@RequestMapping("/api/questions")
public class QuestionController {

    private static final Logger log = LoggerFactory.getLogger(QuestionController.class);

    private static final String CATEGORY_IDS = "java-core, java-collections, concurrency, memory-gc, "
            + "oop-design, exceptions, streams, algorithms, databases, spring, hibernate, "
            + "design-patterns, microservices, rest, networking, security, devops, performance, "
            + "kotlin, messaging, other";

    private final QuestionRepository questions;
    private final AiCliService ai;
    private final ObjectMapper mapper;
    private final RepoPaths repoPaths;

    public QuestionController(QuestionRepository questions,
                              AiCliService ai,
                              ObjectMapper mapper,
                              RepoPaths repoPaths) {
        this.questions = questions;
        this.ai = ai;
        this.mapper = mapper;
        this.repoPaths = repoPaths;
    }

    /** {@code domainId}: the tree the question waits in; {@code note}: context for its generation. */
    public record QuestionDto(String id, String categoryId, String categoryName,
                              int difficulty, Localized question, String domainId, String note) {
    }

    /**
     * @param domainId {@code java} (default) or {@code me}; a question about the candidate is
     *                 kept in English, its topic is generated from the profile in the app
     * @param note     context for that generation (which interview, why it is expected)
     */
    public record AddRequest(String text, String provider, String domainId, String note) {
    }

    /** Me categories the classifier may choose from; the generation contract lists the same five. */
    static final List<String> ME_CATEGORIES =
            List.of("me-intro", "me-experience", "me-motivation", "me-behavioural", "me-logistics");

    /** What an unknown or partial category id ("me", "intro") falls back to. */
    static String meCategory(String categoryId) {
        return categoryId != null && ME_CATEGORIES.contains(categoryId) ? categoryId : "me-experience";
    }

    static final int MAX_NOTE = 12000;

    @GetMapping
    public List<QuestionDto> list() {
        try {
            return questions.list().stream().map(QuestionController::toDto).toList();
        } catch (RuntimeException e) {
            log.warn("Could not list manual questions: {}", e.getMessage());
            return List.of();
        }
    }

    @PostMapping
    public ResponseEntity<?> add(@RequestBody AddRequest request) {
        if (request.text() == null || request.text().isBlank()) {
            return ResponseEntity.badRequest().body("Empty question.");
        }
        String domainId = request.domainId() == null || request.domainId().isBlank()
                ? "java" : request.domainId().trim();
        if (!domainId.equals("java") && !domainId.equals(PrivateDomains.ME)) {
            return ResponseEntity.badRequest().body("Questions can be added to java or me, not " + domainId + ".");
        }
        boolean me = domainId.equals(PrivateDomains.ME);
        if (me) {
            // Ordered again for the same interview, or by a second vacancy: the question is already waiting.
            Optional<ManualQuestion> same = questions.list().stream()
                    .filter(q -> PrivateDomains.ME.equals(q.domainId()))
                    .filter(q -> normalize(q.question().get("en")).equals(normalize(request.text())))
                    .findFirst();
            if (same.isPresent()) {
                return ResponseEntity.ok(toDto(same.get()));
            }
        }
        Path dir;
        try {
            dir = Files.createTempDirectory("classify-");
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body("Could not create temp dir: " + e.getMessage());
        }
        Path jsonPath = dir.resolve("out.json");
        try {
            ai.runForResult(request.provider(), me ? classifyMePrompt(request.text().trim(), jsonPath)
                    : classifyPrompt(request.text().trim(), jsonPath), AiTask.CLASSIFY);
            JsonNode c = mapper.readTree(Files.readString(jsonPath, StandardCharsets.UTF_8));

            String categoryId = text(c, "categoryId", me ? "me-experience" : "other");
            if (me) {
                categoryId = meCategory(categoryId);
            }
            String categoryName = c.hasNonNull("categoryName") ? c.get("categoryName").asText() : null;
            int difficulty = clampDifficulty(c.path("difficulty").asInt(2));
            // One entry per language the classifier translated the question into;
            // the language the user typed in is the fallback for the first one.
            Map<String, String> texts = new LinkedHashMap<>();
            String fallback = request.text().trim();
            for (String lang : ContentLanguages.ALL) {
                String value = text(c, lang, texts.isEmpty() ? fallback : "");
                if (!value.isBlank()) {
                    texts.put(lang, value);
                }
            }

            if (me) {
                // Asked in English at the interview: the English text is the user's own, never a
                // translation back; the other languages only label the tree.
                texts.put("en", fallback);
                categoryName = null;
            }
            ManualQuestion saved = questions.add(categoryId, categoryName, difficulty, texts, domainId,
                    note(request.note()));
            return ResponseEntity.ok(toDto(saved));
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body("Classification failed: " + e.getMessage());
        } catch (RuntimeException e) {
            return ResponseEntity.internalServerError().body("Classification failed: " + e.getMessage());
        } finally {
            deleteDir(dir);
        }
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable String id) {
        String numeric = id.startsWith("manual-") ? id.substring("manual-".length()) : id;
        try {
            questions.delete(Long.parseLong(numeric));
        } catch (NumberFormatException ignored) {
            // bad id — nothing to delete
        }
    }

    private static QuestionDto toDto(ManualQuestion q) {
        return new QuestionDto("manual-" + q.id(), q.categoryId(), q.categoryName(),
                q.difficulty(), q.question(), q.domainId(), q.note());
    }

    private static String note(String note) {
        String t = note == null ? "" : note.strip();
        return t.isEmpty() ? null : t.length() <= MAX_NOTE ? t : t.substring(0, MAX_NOTE);
    }

    static String normalize(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
    }

    /** As {@link #classifyPrompt}, for a question about the candidate: one of the five me categories. */
    private String classifyMePrompt(String question, Path jsonPath) {
        String textFields = ContentLanguages.ALL.stream()
                .map(lang -> "\"" + lang + "\":\"<question in "
                        + ContentLanguages.englishName(lang) + ">\"")
                .collect(java.util.stream.Collectors.joining(","));
        return "Classify an interview question about the candidate themselves (not a technical one). "
                + "Write a JSON object (UTF-8) to the file:\n" + jsonPath.toAbsolutePath() + "\n"
                + "with exactly these fields and nothing else:\n"
                + "{\"categoryId\":\"<id>\",\"difficulty\":<1|2|3>," + textFields + "}\n"
                + "Rules:\n"
                + "- categoryId: exactly one of " + String.join(", ", ME_CATEGORIES) + " (intro: tell me about yourself, "
                + "walk me through your CV; experience: a role, a project, a technology used; motivation: "
                + "why this role, company or country, why you left; behavioural: \"tell me about a time\"; "
                + "logistics: salary, visa, notice period, location).\n"
                + "- difficulty: 1 routine screening, 2 needs a story, 3 hard or sensitive.\n"
                + "- the question in each language (translate it; keep names of technologies, companies "
                + "and task keys as they are).\n"
                + "Write ONLY the JSON to that file; print nothing to stdout.\n\n"
                + "QUESTION:\n" + question;
    }

    private static int clampDifficulty(int d) {
        return d < 1 || d > 3 ? 2 : d;
    }

    private static String text(JsonNode node, String field, String fallback) {
        return node.hasNonNull(field) && !node.get(field).asText().isBlank()
                ? node.get(field).asText() : fallback;
    }

    private String classifyPrompt(String question, Path jsonPath) {
        String textFields = ContentLanguages.ALL.stream()
                .map(lang -> "\"" + lang + "\":\"<question in "
                        + ContentLanguages.englishName(lang) + ">\"")
                .collect(java.util.stream.Collectors.joining(","));
        String langList = ContentLanguages.ALL.stream()
                .map(ContentLanguages::englishName)
                .collect(java.util.stream.Collectors.joining(" and "));
        return "Classify a Java interview question for a catalog. Write a JSON object (UTF-8) to the "
                + "file:\n" + jsonPath.toAbsolutePath() + "\n"
                + "with exactly these fields and nothing else:\n"
                + "{\"categoryId\":\"<id>\",\"categoryName\":\"<only if categoryId is a NEW id>\","
                + "\"difficulty\":<1|2|3>," + textFields + "}\n"
                + "Rules:\n"
                + "- categoryId: pick the single best fit from: " + CATEGORY_IDS + ". If none truly fits, "
                + "invent a NEW kebab-case id (not in that list) and set categoryName to a short human label "
                + "(otherwise omit categoryName).\n"
                + "- difficulty: 1 = Junior, 2 = Middle, 3 = Senior.\n"
                + "- " + String.join(" / ", ContentLanguages.ALL) + ": the question in " + langList
                + " (translate the input; keep code and technical terms like Java, HashMap, hashCode "
                + "untranslated).\n"
                + "Write ONLY the JSON to that file; print nothing to stdout.\n\n"
                + "QUESTION:\n" + question;
    }

    private void deleteDir(Path dir) {
        if (dir == null) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
