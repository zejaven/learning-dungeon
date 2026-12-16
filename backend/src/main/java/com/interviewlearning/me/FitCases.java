package com.interviewlearning.me;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.interviewlearning.config.RepoPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The "company fit" cases: for one vacancy, the company's main problems (found by the Job Search
 * App's deep research) and, per problem, the discussion with the candidate about which of their
 * experience answers it. One JSON file per case in {@code topics-private/.fit/} — private for the
 * reason every {@code me} file is, and a dot-folder so no topic generation takes it for a topic.
 *
 * <p>A case outlives its lesson: a thread can be continued after the lesson is generated (the
 * candidate remembers something later), and the lesson is then rebuilt from the case.
 *
 * <p>What arrives from outside — the research, the problems — is another program's summary of web
 * pages: it is bounded here ({@link #clean}) and fenced wherever a prompt carries it.
 */
@Component
public class FitCases {

    private static final Logger log = LoggerFactory.getLogger(FitCases.class);

    static final String DIR = ".fit";

    static final int MAX_PROBLEMS = 7;
    /** Role tasks come first, but must leave room for the company's own problems. */
    static final int MAX_ROLE_TASKS = 4;
    static final int MAX_TITLE = 300;
    static final int MAX_TEXT = 2000;
    static final int MAX_RESEARCH = 40_000;
    static final int MAX_NOTE = 12_000;
    static final int MAX_STACK = 60;
    static final int MAX_MESSAGE = 4000;
    static final int MAX_MESSAGES = 60;

    public static final String OPEN = "OPEN";
    public static final String PROPOSED = "PROPOSED";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String NO_MATCH = "NO_MATCH";

    public static final String AGENT = "agent";
    public static final String ME = "me";

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /** One line of a thread. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Message {
        public String from;
        public String text;
        public String at;

        public Message() {
        }

        public Message(String from, String text, String at) {
            this.from = from;
            this.text = text;
            this.at = at;
        }
    }

    /** A problem of the company with its thread. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Problem {
        public String id;
        public String title;
        public String detail;
        public String evidence;
        /** {@code STATED} by a source, or {@code INFERRED} by the researcher. */
        public String basis;
        /** {@code ROLE} for a typical task of the role, {@code COMPANY} for a problem of the company. */
        public String kind;
        /** The mapper's verdict: {@code STRONG}, {@code PARTIAL}, {@code NONE}; null until mapped. */
        public String verdict;
        /** The profile sections the story rests on, as refs of the snapshot it was read from. */
        public List<String> refs = new ArrayList<>();
        /** The story as it stands now: proposed by the assistant, accepted by the candidate. */
        public String story;
        public String status = OPEN;
        public List<Message> messages = new ArrayList<>();
        /** The assistant is writing its reply. */
        public boolean pending;
        /** Why the last reply failed; null when it did not. */
        public String error;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Case {
        public String id;
        public long vacancyId;
        public String company;
        public String role;
        /** The vacancy's note from the Job Search App: the interview, the people. */
        public String note;
        /** The research as Markdown: the company part and the role part. */
        public String research;
        public List<String> stack = new ArrayList<>();
        public List<Problem> problems = new ArrayList<>();
        /** {@code PENDING}, {@code RUNNING}, {@code DONE} or {@code FAILED}. */
        public String mapping = "PENDING";
        public String mappingError;
        /** The profile sections the mapping chose for the whole case, as refs of that snapshot. */
        public List<String> pickedRefs = new ArrayList<>();
        /** The profile snapshot the refs were read from ({@code SelfGapsCache.profileHash}). */
        public String profileHash;
        /** The id the lesson is created under. */
        public String topicId;
        public String createdAt;
        public String updatedAt;

        public Optional<Problem> problem(String problemId) {
            return problems.stream().filter(p -> p.id.equals(problemId)).findFirst();
        }
    }

    /** What the Job Search App sends about one problem or role task. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Incoming(String title, String detail, String evidence, String basis, String kind, Integer weight) {
    }

    private final Path dir;

    public FitCases(RepoPaths repoPaths) {
        this.dir = repoPaths.privateTopicsDir().resolve(DIR);
    }

    public synchronized List<Case> all() {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<Case> cases = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().toList()) {
                read(file).ifPresent(cases::add);
            }
        } catch (IOException e) {
            log.warn("Could not list {}: {}", dir, e.getMessage());
        }
        cases.sort(Comparator.comparing((Case c) -> c.updatedAt == null ? "" : c.updatedAt).reversed());
        return cases;
    }

    public synchronized Optional<Case> get(String id) {
        return validId(id) ? read(dir.resolve(id + ".json")) : Optional.empty();
    }

    public synchronized void save(Case fitCase) throws IOException {
        if (!validId(fitCase.id)) {
            throw new IOException("Not a case id: " + fitCase.id);
        }
        Files.createDirectories(dir);
        Path file = dir.resolve(fitCase.id + ".json");
        Path tmp = dir.resolve(fitCase.id + ".json.tmp");
        Files.writeString(tmp, JSON.writeValueAsString(fitCase), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    public synchronized void delete(String id) throws IOException {
        if (validId(id)) {
            Files.deleteIfExists(dir.resolve(id + ".json"));
        }
    }

    private static Optional<Case> read(Path file) {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(JSON.readValue(Files.readString(file, StandardCharsets.UTF_8), Case.class));
        } catch (IOException | RuntimeException e) {
            // never overwritten by a save of something else: a case is found by its own id only
            log.warn("Could not read {}: {}", file, e.getMessage());
            return Optional.empty();
        }
    }

    /** A case id is a file name and part of a topic id: nothing but a slug may be one. */
    static boolean validId(String id) {
        return id != null && id.matches("[a-z0-9][a-z0-9-]{0,90}");
    }

    /** The case id of a vacancy: the company's slug and the vacancy's number. */
    static String caseId(String company, long vacancyId) {
        String slug = slug(company);
        return (slug.isEmpty() ? "company" : slug) + "-" + (vacancyId < 0 ? "m" + -vacancyId : vacancyId);
    }

    /** The lesson's topic id: one per company, so two vacancies of it share the lesson's place. */
    static String topicId(String company) {
        String slug = slug(company);
        return "me-fit-" + (slug.isEmpty() ? "company" : slug);
    }

    static String slug(String text) {
        String slug = clean(text, 60).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return slug.length() <= 40 ? slug : slug.substring(0, 40).replaceAll("-+$", "");
    }

    /**
     * The problems a case discusses, out of everything the research found: the role's typical
     * tasks first (at most {@link #MAX_ROLE_TASKS}), then the company's problems by weight, each
     * title once, {@link #MAX_PROBLEMS} in all. Seven threads is what a person finishes; a
     * twelfth problem would only thin the lesson.
     */
    static List<Problem> choose(List<Incoming> incoming) {
        List<Incoming> items = incoming == null ? List.of() : incoming.stream()
                .filter(i -> i != null && !clean(i.title(), MAX_TITLE).isEmpty()).toList();
        List<Incoming> role = items.stream().filter(i -> "ROLE".equalsIgnoreCase(clean(i.kind(), 16)))
                .limit(MAX_ROLE_TASKS).toList();
        List<Incoming> company = items.stream().filter(i -> !"ROLE".equalsIgnoreCase(clean(i.kind(), 16)))
                .sorted(Comparator.comparingInt((Incoming i) -> i.weight() == null ? 2 : i.weight()).reversed())
                .toList();
        List<Problem> chosen = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Incoming item : Stream.concat(role.stream(), company.stream()).toList()) {
            if (chosen.size() >= MAX_PROBLEMS) {
                break;
            }
            String title = clean(item.title(), MAX_TITLE);
            if (!seen.add(key(title))) {
                continue;
            }
            Problem problem = new Problem();
            problem.title = title;
            problem.detail = clean(item.detail(), MAX_TEXT);
            problem.evidence = clean(item.evidence(), MAX_TEXT);
            problem.basis = "STATED".equalsIgnoreCase(clean(item.basis(), 16)) ? "STATED" : "INFERRED";
            problem.kind = role.contains(item) ? "ROLE" : "COMPANY";
            chosen.add(problem);
        }
        return chosen;
    }

    /**
     * A case's problems after a new research: a problem the candidate has worked on (a message
     * of theirs, or a settled thread) is kept with its thread whether or not the new research
     * names it — their words are not the research's to drop; one of the same title keeps its
     * thread and takes the new wording; the rest are the new choice. Ids stay unique.
     */
    static List<Problem> merge(List<Problem> existing, List<Problem> chosen) {
        List<Problem> merged = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Problem fresh : chosen) {
            Problem old = existing.stream().filter(p -> key(p.title).equals(key(fresh.title))).findFirst().orElse(null);
            if (old != null) {
                old.detail = fresh.detail;
                old.evidence = fresh.evidence;
                old.basis = fresh.basis;
                old.kind = fresh.kind;
                merged.add(old);
                used.add(old.id);
            } else {
                merged.add(fresh);
            }
        }
        for (Problem old : existing) {
            if (!used.contains(old.id) && touched(old)) {
                merged.add(old);
                used.add(old.id);
            }
        }
        // an id is never given twice in a case's life: a client may still hold a dropped problem's
        Set<String> taken = new HashSet<>();
        existing.forEach(p -> taken.add(p.id));
        int next = 1;
        for (Problem problem : merged) {
            if (problem.id == null) {
                while (taken.contains("p" + next)) {
                    next++;
                }
                problem.id = "p" + next;
                taken.add(problem.id);
            }
        }
        return merged;
    }

    /**
     * Clears what a run that no longer exists left behind: the mapping and the replies run on an
     * in-process executor, so at startup a {@code RUNNING} mapping or a {@code pending} reply
     * belongs to a JVM that is gone, and would lock the thread (and the lesson) for good.
     *
     * @return whether anything changed
     */
    static boolean recoverInterrupted(Case fitCase) {
        boolean changed = false;
        if ("RUNNING".equals(fitCase.mapping)) {
            fitCase.mapping = "FAILED";
            fitCase.mappingError = "Interrupted by a restart; run the check again.";
            changed = true;
        }
        for (Problem problem : fitCase.problems) {
            if (problem.pending) {
                problem.pending = false;
                problem.error = "Interrupted by a restart. Send the message again.";
                changed = true;
            }
        }
        return changed;
    }

    /** Whether the candidate has put anything of their own into the thread. */
    static boolean touched(Problem problem) {
        return ACCEPTED.equals(problem.status) || NO_MATCH.equals(problem.status)
                || problem.messages.stream().anyMatch(m -> ME.equals(m.from));
    }

    static String key(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** Trimmed and cut; never null. */
    static String clean(String s, int max) {
        String t = s == null ? "" : s.strip();
        return t.length() <= max ? t : t.substring(0, max).stripTrailing();
    }
}
