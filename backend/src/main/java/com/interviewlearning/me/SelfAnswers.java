package com.interviewlearning.me;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.me.ProfileSnapshot.Section;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the candidate said when a {@code me} generation asked about a gap in
 * the profile: an answer, or "I do not know". Kept in the private topic root,
 * outside Git, and read into every later generation as profile sections of
 * their own ({@code A1…}), so a question is asked once.
 *
 * <p>An answer may be marked approximate: given from memory, or a likely
 * answer the AI proposed and the candidate accepted. The topic prompt is told
 * to say such a fact hedged, never as a measured one.
 */
@Component
public class SelfAnswers {

    private static final Logger log = LoggerFactory.getLogger(SelfAnswers.class);

    static final String FILE = ".answers.json";
    /** What the prompt names as the source of an answer section. */
    static final String SOURCE = "the candidate's own answers";
    static final String PREFIX = "A";

    static final int MAX_QUESTION = 400;
    static final int MAX_ANSWER = 2000;

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /**
     * @param question    the gap, as it was asked
     * @param answer      the candidate's answer; blank when {@code unknown}
     * @param unknown     the candidate does not know or remember
     * @param approximate the answer is an estimate or a recollection
     * @param topic       the interview question the gap came up for
     * @param at          the day it was recorded
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Answer(String question, String answer, boolean unknown, boolean approximate,
                         String topic, String at) {
    }

    private final Path file;

    public SelfAnswers(RepoPaths repoPaths) {
        this.file = repoPaths.privateTopicsDir().resolve(FILE);
    }

    /** Every recorded answer, oldest first. An unreadable file reads as none: it must not stop a generation. */
    public synchronized List<Answer> all() {
        try {
            return read();
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read {}: {}", file, e.getMessage());
            return List.of();
        }
    }

    private List<Answer> read() throws IOException {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        List<Answer> read = JSON.readValue(Files.readString(file, StandardCharsets.UTF_8), new TypeReference<>() {
        });
        return read == null ? List.of() : read;
    }

    /**
     * Records answers given for {@code topic}; a question answered before is replaced.
     *
     * <p>A file that cannot be read is never overwritten: merged with "no answers" it would
     * lose every earlier one. It is set aside as {@code .answers.json.unreadable-<millis>}
     * for the candidate to repair, and a new file is started.
     */
    public synchronized void save(String topic, List<Answer> incoming) throws IOException {
        List<Answer> existing;
        try {
            existing = read();
        } catch (IOException | RuntimeException e) {
            Path aside = file.resolveSibling(FILE + ".unreadable-" + System.currentTimeMillis());
            Files.move(file, aside);
            log.warn("Could not read {} ({}); kept it as {} and started a new one.", file, e.getMessage(), aside);
            existing = List.of();
        }
        List<Answer> merged = merge(existing, incoming, topic, LocalDate.now().toString());
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(FILE + ".tmp");
        Files.writeString(tmp, JSON.writeValueAsString(merged), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * {@code existing} with {@code incoming} applied. An entry that is neither
     * an answer nor "unknown" is skipped: leaving a field empty means "ask me
     * again", not "I do not know".
     */
    static List<Answer> merge(List<Answer> existing, List<Answer> incoming, String topic, String today) {
        Map<String, Answer> byQuestion = new LinkedHashMap<>();
        for (Answer a : existing) {
            byQuestion.put(key(a.question()), a);
        }
        for (Answer a : incoming == null ? List.<Answer>of() : incoming) {
            String question = cut(a.question(), MAX_QUESTION);
            String answer = cut(a.answer(), MAX_ANSWER);
            if (question.isEmpty() || (answer.isEmpty() && !a.unknown())) {
                continue;
            }
            boolean unknown = answer.isEmpty();
            byQuestion.put(key(question), new Answer(question, answer, unknown, !unknown && a.approximate(),
                    cut(topic, MAX_QUESTION), today));
        }
        return new ArrayList<>(byQuestion.values());
    }

    /** The answers as profile sections, {@code A1…} in file order. */
    static List<Section> sections(List<Answer> answers) {
        List<Section> out = new ArrayList<>();
        for (Answer a : answers) {
            String text;
            if (a.unknown()) {
                text = "The candidate does not know or does not remember this. It is not a fact to state, "
                        + "to guess or to ask for again.";
            } else if (a.approximate()) {
                text = a.answer() + "\n\n(Approximate: an estimate or a recollection, not a measured or "
                        + "checked fact. Say it hedged: \"roughly\", \"as far as I remember\".)";
            } else {
                text = a.answer();
            }
            out.add(new Section(PREFIX + (out.size() + 1), SOURCE, a.question(), text));
        }
        return out;
    }

    /** The refs, among {@code sections(answers)}, of the answers recorded for this interview question. */
    static List<String> refsFor(List<Answer> answers, String topic) {
        List<String> refs = new ArrayList<>();
        for (int i = 0; i < answers.size(); i++) {
            if (key(answers.get(i).topic()).equals(key(topic))) {
                refs.add(PREFIX + (i + 1));
            }
        }
        return refs;
    }

    static boolean isAnswer(Section section) {
        return section.ref().startsWith(PREFIX);
    }

    private static String key(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String cut(String s, int max) {
        String t = s == null ? "" : s.strip();
        return t.length() <= max ? t : t.substring(0, max).stripTrailing();
    }
}
