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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The last gaps check of each question, so closing the dialog without generating
 * does not cost the two AI runs again next time. Kept in the private topic root,
 * outside Git ({@code .gaps.json}), like the answers.
 *
 * <p>An entry stands for the same question, note, rebuilt topic and UI language.
 * It remembers which profile snapshot it read: once the profile changes it is still
 * shown, marked stale, since a profile filled in since may answer a gap and the
 * candidate decides whether that is worth a new check. Gaps answered since (or
 * marked unknown) are left out on reading, so a stored check never asks what
 * {@link SelfAnswers} already holds. The dialog can always ask for a fresh check.
 */
@Component
public class SelfGapsCache {

    private static final Logger log = LoggerFactory.getLogger(SelfGapsCache.class);

    static final String FILE = ".gaps.json";
    static final int MAX_ENTRIES = 50;

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /**
     * @param key     {@link #key} of the request
     * @param profile {@link #profileHash} of the snapshot the check read
     * @param at      the day of the check
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(String key, String profile, String at, List<SelfGaps.Gap> gaps, List<String> refs) {
    }

    private final Path file;

    public SelfGapsCache(RepoPaths repoPaths) {
        this.file = repoPaths.privateTopicsDir().resolve(FILE);
    }

    /** The check stored for {@code key}, whatever profile it read; compare {@link Entry#profile()} to tell. */
    public synchronized Optional<Entry> get(String key) {
        return read().stream().filter(e -> e.key().equals(key)).findFirst();
    }

    /** Stores a readable check, replacing the earlier one of the same key; the oldest entries go first. */
    public synchronized void put(Entry entry) {
        List<Entry> all = new ArrayList<>(read());
        all.removeIf(e -> e.key().equals(entry.key()));
        all.add(entry);
        while (all.size() > MAX_ENTRIES) {
            all.remove(0);
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, JSON.writeValueAsString(all), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            // Only a cache: the next check simply runs the AI again.
            log.warn("Could not write {}: {}", file, e.getMessage());
        }
    }

    /** Unreadable reads as empty: it is a cache, and the next write replaces it. */
    private List<Entry> read() {
        try {
            if (!Files.isRegularFile(file)) {
                return List.of();
            }
            List<Entry> read = JSON.readValue(Files.readString(file, StandardCharsets.UTF_8), new TypeReference<>() {
            });
            return read == null ? List.of()
                    : read.stream().filter(e -> e.key() != null && e.profile() != null && e.gaps() != null
                    && e.refs() != null).toList();
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read {}: {}", file, e.getMessage());
            return List.of();
        }
    }

    static Entry entry(String key, String profile, List<SelfGaps.Gap> gaps, List<String> refs) {
        return new Entry(key, profile, LocalDate.now().toString(), gaps, refs);
    }

    /** What makes two checks the same: the question, its note, the rebuilt topic and the language asked in. */
    static String key(String question, String note, String replaceId, String uiLanguage) {
        return sha(norm(question) + "\n" + norm(note) + "\n" + norm(replaceId) + "\n" + norm(uiLanguage));
    }

    /** The profile snapshot without the candidate's answers, which are applied on reading instead. */
    static String profileHash(List<Section> profile) {
        StringBuilder sb = new StringBuilder();
        for (Section s : profile) {
            sb.append(s.ref()).append('\n').append(s.heading()).append('\n').append(s.text()).append('\u0000');
        }
        return sha(sb.toString());
    }

    /** {@code gaps} without the ones the candidate has answered, or said they do not know, since. */
    static List<SelfGaps.Gap> unanswered(List<SelfGaps.Gap> gaps, List<SelfAnswers.Answer> recorded) {
        List<String> asked = recorded.stream().map(a -> norm(a.question())).toList();
        return gaps.stream().filter(g -> !asked.contains(norm(g.question()))).toList();
    }

    private static String norm(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String sha(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
