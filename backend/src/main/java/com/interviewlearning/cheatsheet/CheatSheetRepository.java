package com.interviewlearning.cheatsheet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.lang.ContentLanguages;
import com.interviewlearning.topics.PrivateDomains;
import com.interviewlearning.topics.TopicDtos.TopicDetail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Reads a topic's cheat sheet per request, like the topics themselves. Where it
 * comes from, in order:
 * <ul>
 *   <li>{@code file}: {@code cheatsheet.<lang>.md}, generated (or hand-written);</li>
 *   <li>{@code sections}: a {@code me} or {@code company} topic is never generated
 *       one, its short answer and key facts are cut out of the explanation;</li>
 *   <li>{@code atoms}: the lesson's atom summaries, until a sheet is generated;</li>
 *   <li>{@code none}.</li>
 * </ul>
 */
@Service
public class CheatSheetRepository {

    private static final Logger log = LoggerFactory.getLogger(CheatSheetRepository.class);

    private final RepoPaths repoPaths;
    private final ObjectMapper mapper;

    public CheatSheetRepository(RepoPaths repoPaths, ObjectMapper mapper) {
        this.repoPaths = repoPaths;
        this.mapper = mapper;
    }

    /**
     * @param source {@code file}, {@code sections}, {@code atoms} or {@code none}
     * @param texts  the sheet per language, without its stamp
     * @param stale  the languages whose explanation changed since their sheet was made
     */
    public record CheatSheetView(String source, Map<String, String> texts, List<String> stale) {
    }

    /** Whether the folder holds a sheet file in any language. */
    public static boolean exists(Path topicDir) {
        return ContentLanguages.ALL.stream()
                .anyMatch(lang -> Files.isRegularFile(topicDir.resolve(CheatSheetText.fileName(lang))));
    }

    public CheatSheetView read(TopicDetail topic) {
        Path dir = repoPaths.topicDir(topic.id());
        if (PrivateDomains.isPrivate(topic.domainId())) {
            Function<String, String> cut = PrivateDomains.ME.equals(topic.domainId())
                    ? CheatSheetText::fromSelfTopic : CheatSheetText::fromCompanyTopic;
            Map<String, String> texts = new LinkedHashMap<>();
            for (String lang : topic.explanation().languages()) {
                String sheet = cut.apply(topic.explanation().get(lang));
                if (sheet != null) {
                    texts.put(lang, sheet);
                }
            }
            return new CheatSheetView(texts.isEmpty() ? "none" : "sections", texts, List.of());
        }

        Map<String, String> texts = new LinkedHashMap<>();
        List<String> stale = new ArrayList<>();
        for (String lang : ContentLanguages.ALL) {
            Path file = dir.resolve(CheatSheetText.fileName(lang));
            if (!Files.isRegularFile(file)) {
                continue;
            }
            String text = readString(file);
            if (text == null || CheatSheetText.body(text).isBlank()) {
                continue;
            }
            texts.put(lang, CheatSheetText.body(text).strip());
            String explanation = topic.explanation().get(lang);
            // A sheet without a stamp (written by hand) is never called outdated: nothing says so.
            CheatSheetText.sourceOf(text)
                    .filter(hash -> explanation != null && !hash.equals(CheatSheetText.sourceHash(explanation)))
                    .ifPresent(hash -> stale.add(lang));
        }
        if (!texts.isEmpty()) {
            return new CheatSheetView("file", texts, stale);
        }

        JsonNode atoms = readAtoms(dir.resolve("learning-atoms.json"));
        if (atoms != null) {
            for (String lang : ContentLanguages.ALL) {
                String sheet = CheatSheetText.fromAtoms(atoms, lang);
                if (sheet != null) {
                    texts.put(lang, sheet);
                }
            }
        }
        return new CheatSheetView(texts.isEmpty() ? "none" : "atoms", texts, List.of());
    }

    private static String readString(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Could not read {}: {}", file, e.getMessage());
            return null;
        }
    }

    private JsonNode readAtoms(Path file) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            JsonNode root = mapper.readTree(file.toFile());
            return root != null && root.path("atoms").isArray() ? root : null;
        } catch (IOException e) {
            return null;
        }
    }
}
