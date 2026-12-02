package com.interviewlearning.me;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The candidate's facts, read from the profile snapshot the Job Search App
 * exports: {@code candidate-profile.md}, {@code resume.md} and
 * {@code screening-answers.md} in the folder {@code app.me.profile-dir} names,
 * plus the optional {@code work-tasks.md} and {@code employers.md}.
 * It is the only source a {@code me} topic may take facts from.
 *
 * <p>The files are read on every generation, so a fresh export is picked up
 * without a restart. They are cut into {@link Section}s so a prompt can carry
 * the few a question needs rather than the whole profile: the outline (refs and
 * headings, no content) goes to a cheap picker run, and only the sections it
 * names go to the run that writes the topic.
 */
@Component
public class ProfileSnapshot {

    static final String PROFILE = "candidate-profile.md";
    static final String RESUME = "resume.md";
    static final String SCREENING = "screening-answers.md";
    /** Optional: the candidate's real work tasks, described from their commits by the Job Search App. */
    static final String WORK_TASKS = "work-tasks.md";

    /**
     * Optional: the companies the candidate worked at, as their own websites describe them — a
     * brief per company, researched by the Job Search App (Profile → Former employers). An
     * interviewer asks "what does Voximplant do?" about the CV; the profile itself only names it.
     */
    static final String EMPLOYERS = "employers.md";

    /** The ref prefix of a work-task section. They are long, so they are never sent wholesale. */
    static final String WORK_TASK_PREFIX = "W";

    /** The ref prefix of a former employer's brief; like a work task, depth to pick, never sent wholesale. */
    static final String EMPLOYER_PREFIX = "E";

    /**
     * One piece of the snapshot.
     *
     * @param ref     short stable handle the picker answers with: {@code P3}, {@code R1}, {@code S12}
     * @param source  the file it came from
     * @param heading what it is about; for a screening answer, the question asked
     * @param text    the content, heading line excluded
     */
    public record Section(String ref, String source, String heading, String text) {
    }

    private final String configuredDir;

    public ProfileSnapshot(@Value("${app.me.profile-dir:}") String configuredDir) {
        this.configuredDir = configuredDir == null ? "" : configuredDir.trim();
    }

    /** Why no topic can be generated right now, or empty when the snapshot is usable. */
    public Optional<String> problem() {
        if (configuredDir.isEmpty()) {
            return Optional.of("The profile snapshot is not configured. Set `me.profile-dir` in "
                    + "config/secret.yml to the folder holding " + PROFILE + " (the vault the Job "
                    + "Search App exports to), then restart the app.");
        }
        Path dir = Path.of(configuredDir);
        if (!Files.isRegularFile(dir.resolve(PROFILE))) {
            return Optional.of("No " + PROFILE + " in " + dir.toAbsolutePath()
                    + " (me.profile-dir). Export the profile from the Job Search App first.");
        }
        return Optional.empty();
    }

    /**
     * Every section of the snapshot. The profile is required; the resume and the
     * screening answers add to it when they are there.
     */
    public List<Section> sections() throws IOException {
        Optional<String> problem = problem();
        if (problem.isPresent()) {
            throw new IllegalStateException(problem.get());
        }
        Path dir = Path.of(configuredDir);
        return parse(read(dir.resolve(PROFILE)), read(dir.resolve(RESUME)), read(dir.resolve(SCREENING)),
                read(dir.resolve(WORK_TASKS)), read(dir.resolve(EMPLOYERS)));
    }

    private static String read(Path file) throws IOException {
        return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
    }

    static List<Section> parse(String profile, String resume, String screening) {
        return parse(profile, resume, screening, "");
    }

    static List<Section> parse(String profile, String resume, String screening, String workTasks) {
        return parse(profile, resume, screening, workTasks, "");
    }

    static List<Section> parse(String profile, String resume, String screening, String workTasks, String employers) {
        List<Section> sections = new ArrayList<>();
        sections.addAll(profileSections(profile));
        sections.addAll(resumeSections(resume));
        sections.addAll(screeningSections(screening));
        sections.addAll(entrySections(workTasks, WORK_TASK_PREFIX, WORK_TASKS));
        sections.addAll(entrySections(employers, EMPLOYER_PREFIX, EMPLOYERS));
        return sections;
    }

    /** Whether the section is a work task ({@code W…}): detail to pick from, not part of the base profile. */
    public static boolean isWorkTask(Section section) {
        return section.ref().startsWith(WORK_TASK_PREFIX);
    }

    /** Whether the section is a former employer's brief ({@code E…}). */
    public static boolean isEmployer(Section section) {
        return section.ref().startsWith(EMPLOYER_PREFIX);
    }

    /** Detail to pick from — a work task or a former employer — never part of "the whole profile". */
    public static boolean isDetail(Section section) {
        return isWorkTask(section) || isEmployer(section);
    }

    private static final Pattern WORK_TASK_ENTRY = Pattern.compile("^###\\s+(.+?)\\s*$");

    /**
     * work-tasks.md and employers.md: one {@code ###} entry each — {@code <key> — <title>} for a
     * task, the company's name for an employer — its text below with deeper headings. Each is a
     * section of its own, so a question about one technology pulls the one or two tasks that used
     * it, and a question about one employer that employer's brief. Text before the first entry is
     * an intro and is dropped.
     */
    private static List<Section> entrySections(String text, String prefix, String source) {
        List<Section> out = new ArrayList<>();
        String heading = null;
        StringBuilder body = new StringBuilder();
        for (String line : stripFrontmatter(text).split("\n", -1)) {
            Matcher m = WORK_TASK_ENTRY.matcher(line.stripTrailing());
            if (m.matches()) {
                if (heading != null) {
                    add(out, prefix, source, heading, body);
                }
                body.setLength(0);
                heading = m.group(1);
            } else {
                body.append(line).append('\n');
            }
        }
        if (heading != null) {
            add(out, prefix, source, heading, body);
        }
        return out;
    }

    /**
     * The outline a picker chooses from: refs and headings, never the content — except a
     * work task's technologies, one bounded line under its heading. A heading names what
     * was built, not in what: "Web control panel for a modded Minecraft server" says
     * nothing of Python, and a question about Python years once went without that project.
     */
    public static String outline(List<Section> sections) {
        StringBuilder sb = new StringBuilder();
        String source = null;
        for (Section s : sections) {
            if (!s.source().equals(source)) {
                source = s.source();
                sb.append(source).append(":\n");
            }
            sb.append("  ").append(s.ref()).append(" — ").append(s.heading()).append("\n");
            String tech = isWorkTask(s) ? technologies(s.text()) : "";
            if (!tech.isEmpty()) {
                sb.append("      technologies: ").append(tech).append("\n");
            }
        }
        return sb.toString();
    }

    /** The technologies line of the outline is cut at a comma before this many characters. */
    static final int MAX_TECHNOLOGIES = 200;

    private static final Pattern TECHNOLOGIES = Pattern.compile("(?m)^#{3,6}\\s+Technologies\\s*$");

    /**
     * A work task's "Technologies" paragraph as one line for the outline: the names
     * without their parenthesised details ("Spring (services, events)" → "Spring"), cut
     * at a comma within {@link #MAX_TECHNOLOGIES}. Empty when the task has no such section.
     */
    static String technologies(String text) {
        Matcher m = TECHNOLOGIES.matcher(text);
        if (!m.find()) {
            return "";
        }
        StringBuilder para = new StringBuilder();
        for (String line : text.substring(m.end()).split("\n", -1)) {
            String t = line.strip();
            if (t.startsWith("#") || (t.isEmpty() && para.length() > 0)) {
                break;
            }
            para.append(t).append(' ');
        }
        String flat = para.toString();
        String prev;
        do { // nested parentheses, innermost first
            prev = flat;
            flat = flat.replaceAll("\\s*\\([^()]*\\)", "");
        } while (!flat.equals(prev));
        flat = flat.replaceAll("\\s+", " ").replaceAll("\\s+([,;.])", "$1").strip();
        if (flat.length() <= MAX_TECHNOLOGIES) {
            return flat;
        }
        int cut = flat.lastIndexOf(',', MAX_TECHNOLOGIES);
        return (cut > 0 ? flat.substring(0, cut) : flat.substring(0, MAX_TECHNOLOGIES)).strip() + ", …";
    }

    private static final Pattern H2_OR_H3 = Pattern.compile("^(##|###)\\s+(.+?)\\s*$");

    /**
     * candidate-profile.md: an H1 with the name and title, then H2 sections whose
     * entries (one job, one degree) are H3s. Each H3 is its own section, named
     * {@code "<H2> › <H3>"}, so one job can be picked without the rest.
     */
    private static List<Section> profileSections(String text) {
        List<Section> out = new ArrayList<>();
        String h2 = "";
        String heading = "Name and title";
        StringBuilder body = new StringBuilder();
        for (String line : stripFrontmatter(text).split("\n", -1)) {
            Matcher m = H2_OR_H3.matcher(line.stripTrailing());
            if (m.matches()) {
                add(out, "P", PROFILE, heading, body);
                if ("##".equals(m.group(1))) {
                    h2 = m.group(2);
                    heading = h2;
                } else {
                    heading = h2.isEmpty() ? m.group(2) : h2 + " › " + m.group(2);
                }
            } else {
                body.append(line).append('\n');
            }
        }
        add(out, "P", PROFILE, heading, body);
        return out;
    }

    /** resume.md is plain text: a section starts at a line in capitals (PROFESSIONAL EXPERIENCE). */
    private static List<Section> resumeSections(String text) {
        List<Section> out = new ArrayList<>();
        String heading = "Header";
        StringBuilder body = new StringBuilder();
        for (String line : stripFrontmatter(text).split("\n", -1)) {
            String t = line.strip();
            if (isCapsHeading(t)) {
                add(out, "R", RESUME, heading, body);
                heading = t;
            } else {
                body.append(line).append('\n');
            }
        }
        add(out, "R", RESUME, heading, body);
        return out;
    }

    private static boolean isCapsHeading(String line) {
        return line.length() >= 4 && line.matches("[A-Z][A-Z &/,-]*[A-Z]");
    }

    private static final Pattern SCREENING_ENTRY = Pattern.compile("^###\\s+\\d+\\.\\s+(.+?)\\s*$");

    /** screening-answers.md: entries {@code ### N. <question>} followed by the answer. Text before the first is an intro and is dropped. */
    private static List<Section> screeningSections(String text) {
        List<Section> out = new ArrayList<>();
        String heading = null;
        StringBuilder body = new StringBuilder();
        for (String line : stripFrontmatter(text).split("\n", -1)) {
            Matcher m = SCREENING_ENTRY.matcher(line.stripTrailing());
            if (m.matches()) {
                if (heading != null) {
                    add(out, "S", SCREENING, heading, body);
                }
                body.setLength(0);
                heading = m.group(1);
            } else {
                body.append(line).append('\n');
            }
        }
        if (heading != null) {
            add(out, "S", SCREENING, heading, body);
        }
        return out;
    }

    /** Closes the section being collected; one with no content is not a section. */
    private static void add(List<Section> out, String prefix, String source, String heading, StringBuilder body) {
        String text = body.toString().strip();
        body.setLength(0);
        if (!text.isEmpty()) {
            long sameFile = out.stream().filter(s -> s.source().equals(source)).count();
            out.add(new Section(prefix + (sameFile + 1), source, heading, text));
        }
    }

    /** The exported files open with a YAML block ({@code type}, {@code updated}, {@code source}) that is not profile content. */
    private static String stripFrontmatter(String text) {
        String t = text.replace("\r\n", "\n");
        if (t.startsWith("---\n")) {
            int end = t.indexOf("\n---", 3);
            if (end >= 0) {
                int next = t.indexOf('\n', end + 1);
                return next < 0 ? "" : t.substring(next + 1);
            }
        }
        return t;
    }
}
