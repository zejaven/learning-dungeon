package com.interviewlearning.cheatsheet;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pure side of a topic's cheat sheet ({@code cheatsheet.<lang>.md}): the
 * source stamp that says which explanation it was made from, the shape every
 * sheet must have, and the sheets that are not generated but cut out of what
 * the topic already holds. No Spring and no files, so all of it is pinned by
 * {@code CheatSheetTextTest}.
 */
public final class CheatSheetText {

    /**
     * The hard ceiling of one sheet without its stamp. The contract asks for
     * 150-300 words, a two-to-three-minute read; this leaves room for a Russian
     * sheet, whose words are longer, and stops a sheet that turned into a
     * second explanation.
     */
    public static final int MAX_CHARS = 3500;

    /** At least the definitions and one more section. */
    public static final int MIN_SECTIONS = 2;

    private static final Pattern STAMP = Pattern.compile("\\A\\s*<!--\\s*cheatsheet-source:\\s*([0-9a-f]+)\\s*-->[ \\t]*\\R*");
    private static final Pattern SECTION = Pattern.compile("(?m)^## +(.+)$");

    private CheatSheetText() {
    }

    public static String fileName(String lang) {
        return "cheatsheet." + lang + ".md";
    }

    /**
     * A short fingerprint of an explanation. Line endings and surrounding
     * whitespace do not count, so a checkout with CRLF endings is not "changed".
     */
    public static String sourceHash(String explanation) {
        String normalized = explanation == null ? "" : explanation.replace("\r\n", "\n").strip();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The sheet with its stamp set to {@code hash}, replacing any stamp it had. */
    public static String stamp(String text, String hash) {
        return "<!-- cheatsheet-source: " + hash + " -->\n\n" + body(text).strip() + "\n";
    }

    /** The hash the sheet was stamped with, if any. */
    public static Optional<String> sourceOf(String text) {
        Matcher m = STAMP.matcher(text == null ? "" : text);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /** The sheet without its stamp: what is shown. */
    public static String body(String text) {
        return STAMP.matcher(text == null ? "" : text).replaceFirst("");
    }

    /** What is wrong with a sheet's shape; empty when it may be kept. */
    public static List<String> problems(String body) {
        List<String> out = new ArrayList<>();
        String text = body == null ? "" : body.strip();
        if (text.isEmpty()) {
            out.add("the sheet is empty");
            return out;
        }
        if (text.length() > MAX_CHARS) {
            out.add("the sheet is " + text.length() + " characters long; the limit is " + MAX_CHARS
                    + ", so cut it to the essentials");
        }
        long sections = SECTION.matcher(text).results().count();
        if (sections < MIN_SECTIONS) {
            out.add("the sheet has " + sections + " `## ` section(s); it needs at least " + MIN_SECTIONS);
        }
        if (Pattern.compile("(?m)^# ").matcher(text).find()) {
            out.add("the sheet has a `# ` title; the page shows the topic's title itself");
        }
        if (text.contains("```mermaid")) {
            out.add("the sheet has a Mermaid diagram; a cheat sheet has none");
        }
        if (Pattern.compile("!\\[[^]]*]\\(").matcher(text).find()) {
            out.add("the sheet has an image; a cheat sheet has none");
        }
        return out;
    }

    /** One {@code ## } section of a Markdown text. */
    public record Section(String heading, String body) {
    }

    public static List<Section> sections(String markdown) {
        List<Section> out = new ArrayList<>();
        if (markdown == null) {
            return out;
        }
        Matcher m = SECTION.matcher(markdown);
        List<int[]> starts = new ArrayList<>();
        while (m.find()) {
            starts.add(new int[]{m.start(), m.end()});
        }
        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1)[0] : markdown.length();
            String heading = markdown.substring(starts.get(i)[0] + 3, starts.get(i)[1]).strip();
            out.add(new Section(heading, markdown.substring(starts.get(i)[1], end).strip()));
        }
        return out;
    }

    /**
     * The sheet of a topic about the candidate ({@code me}): the short answer and
     * the key facts, both already in the topic. Its contract fixes the sections'
     * order but writes the headings in the file's language, so the key facts are
     * found by name first and by position second.
     */
    public static String fromSelfTopic(String explanation) {
        List<Section> s = sections(explanation);
        Section answer = s.size() > 1 ? s.get(1) : null;
        Section facts = keyFacts(s).orElse(s.size() > 3 ? s.get(3) : null);
        return joined(answer, facts);
    }

    /**
     * The sheet of a topic about an employer ({@code company}): the one-minute
     * answer (always the first section) and the key facts (found by name: the
     * sections before them may be skipped).
     */
    public static String fromCompanyTopic(String explanation) {
        List<Section> s = sections(explanation);
        return joined(s.isEmpty() ? null : s.get(0), keyFacts(s).orElse(null));
    }

    private static Optional<Section> keyFacts(List<Section> sections) {
        return sections.stream()
                .filter(x -> {
                    String h = x.heading().toLowerCase();
                    return h.contains("key facts") || h.contains("ключев");
                })
                .findFirst();
    }

    private static String joined(Section first, Section second) {
        StringBuilder sb = new StringBuilder();
        for (Section x : new Section[]{first, second}) {
            if (x != null && !x.body().isBlank()) {
                if (!sb.isEmpty()) {
                    sb.append("\n\n");
                }
                sb.append("## ").append(x.heading()).append("\n\n").append(x.body());
            }
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    /**
     * A stand-in for a topic that has a lesson but no sheet yet: each atom's
     * title and one-line summary. It lacks the numbers and traps of a real
     * sheet, but it costs nothing and exists for every topic with a lesson.
     */
    public static String fromAtoms(JsonNode atoms, String lang) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode atom : atoms.path("atoms")) {
            String title = atom.path("title").path(lang).asText("").strip();
            String summary = atom.path("summary").path(lang).asText("").strip();
            if (title.isEmpty() && summary.isEmpty()) {
                continue;
            }
            sb.append("- **").append(title).append("**");
            if (!summary.isEmpty()) {
                sb.append(" — ").append(summary);
            }
            sb.append('\n');
        }
        return sb.isEmpty() ? null : sb.toString();
    }
}
