package com.interviewlearning.me;

import com.interviewlearning.generation.LearnerNote;
import com.interviewlearning.generation.TopicPromptBuilder;
import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.me.ProfileSnapshot.Section;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The two prompts of a {@code me} topic generation, as pure text functions: the
 * picker, which sees the profile's outline and names the sections a question
 * needs, and the topic prompt, which carries those sections and nothing else of
 * the profile.
 */
final class SelfTopicPrompts {

    private SelfTopicPrompts() {
    }

    /**
     * Asks which profile sections the question needs. The run sees headings only;
     * it answers with refs ({@code P2, S14}), read back by {@link #picked}.
     */
    static String picker(TopicGenSpec spec, List<Section> sections) {
        StringBuilder sb = new StringBuilder();
        sb.append("A candidate is preparing an answer to an interview question about themselves. ")
                .append("Below is the OUTLINE of their profile: section refs and headings, without the ")
                .append("content. Choose the sections whose content is needed to write a specific, ")
                .append("factual answer to the question and to the follow-up questions an interviewer ")
                .append("would ask next.\n")
                .append("- When in doubt, include the section: a missing fact stops the generation, an ")
                .append("extra section only costs a few lines.\n")
                .append("- Leave out what the question clearly does not touch.\n")
                .append("- Sections whose ref starts with W are real work tasks the candidate did, each a ")
                .append("full page. Choose only the ones this question is about (a technology, a kind of ")
                .append("problem, a project it names or clearly needs an example of), at most ")
                .append(MAX_WORK_TASKS).append(", the most needed first: when more are named, the ")
                .append("first ones are kept. A project or task the question or its notes mention by name ")
                .append("is always needed.\n")
                .append("- Sections whose ref starts with E describe a company the candidate worked at, ")
                .append("as the company's own website presents it (what it does, its product, customers). ")
                .append("Choose a company's section when the question names that employer or asks what ")
                .append("the candidate's employer did; not for a question only about the candidate's own work.\n")
                .append("- Sections whose ref starts with A are what the candidate answered when asked ")
                .append("about a gap before, the heading being the question asked. Include every one ")
                .append("that touches this question, also those saying a fact is not known.\n")
                .append("Reply with ONE line: the refs separated by commas, e.g. `P1, P3, S12`. No other ")
                .append("text. Do not create or edit files.\n\n")
                .append("QUESTION:\n").append(text(spec.question())).append("\n");
        if (!text(spec.note()).isEmpty()) {
            sb.append("\nNOTES ON THE QUESTION (how it was asked and answered before):\n")
                    .append(text(spec.note())).append("\n");
        }
        sb.append("\nPROFILE OUTLINE:\n").append(ProfileSnapshot.outline(sections));
        return sb.toString();
    }

    private static final Pattern REF = Pattern.compile("\\b[PRSWAE]\\d+\\b");

    /** Work-task sections are a page each: more than this in one prompt drowns the question. */
    static final int MAX_WORK_TASKS = 6;

    /**
     * The sections the picker named, in profile order. An answer naming no known
     * ref (a refusal, an error, prose) selects everything: sending too much is
     * the safe failure, sending nothing would stop the generation for no reason.
     *
     * <p>The work-task cap keeps the ones the picker named FIRST, not the most
     * significant ones: significance ranks a task in the career, not its use to this
     * question — a question about Python once lost the one small project that was
     * all about Python to six larger ones that merely touched it.
     */
    static List<Section> picked(List<Section> sections, String answer) {
        Set<String> known = new HashSet<>();
        sections.forEach(s -> known.add(s.ref()));
        Set<String> keep = new HashSet<>();
        int workTasks = 0;
        Matcher m = REF.matcher(answer == null ? "" : answer);
        while (m.find()) {
            String ref = m.group();
            if (!known.contains(ref) || keep.contains(ref)) {
                continue;
            }
            if (!ref.startsWith(ProfileSnapshot.WORK_TASK_PREFIX) || workTasks++ < MAX_WORK_TASKS) {
                keep.add(ref);
            }
        }
        List<Section> chosen = sections.stream().filter(s -> keep.contains(s.ref())).toList();
        return chosen.isEmpty() ? withoutWorkTasks(sections) : chosen;
    }

    /** Last words of a task key that name a kind of thing, not the thing: "chat-sync-bot" is named as "chat sync". */
    private static final Set<String> GENERIC_KEY_WORDS = Set.of("bot", "app", "application", "service", "api",
            "backend", "frontend", "server", "project", "web", "ui", "tool", "tools", "lib", "library");

    /**
     * {@code chosen} plus the work tasks the question or its note names by their key
     * ({@link #named}), in profile order. Those come on top of the cap: the picker sees
     * headings only and may rank them out, and a question that names a project is
     * answered from that project's page or not at all.
     */
    static List<Section> withNamed(TopicGenSpec spec, List<Section> sections, List<Section> chosen) {
        Set<String> refs = new HashSet<>();
        chosen.forEach(s -> refs.add(s.ref()));
        named(spec, sections).forEach(s -> refs.add(s.ref()));
        return sections.stream().filter(s -> refs.contains(s.ref())).toList();
    }

    /**
     * The work tasks whose key ({@code <key> — <title>}) the question or its note
     * contains as words: "stock-price-prediction-bot" in "your stock price prediction
     * project", "PB-463" in "the PB-463 fix". At most {@link #MAX_WORK_TASKS}.
     */
    static List<Section> named(TopicGenSpec spec, List<Section> sections) {
        String said = " " + words(text(spec.question()) + " " + text(spec.note())) + " ";
        List<Section> out = new ArrayList<>();
        for (Section s : sections) {
            if (out.size() >= MAX_WORK_TASKS) {
                break;
            }
            String phrase = ProfileSnapshot.isWorkTask(s) ? keyPhrase(s.heading()) : "";
            if (!phrase.isEmpty() && said.contains(" " + phrase + " ")) {
                out.add(s);
            }
        }
        return out;
    }

    /**
     * A task key as the words a person would say, generic last words dropped; empty
     * when what is left is one plain word ("dungeon"), which a question may say
     * without meaning the project.
     */
    static String keyPhrase(String heading) {
        int dash = heading.indexOf(" — ");
        String key = words(dash < 0 ? heading : heading.substring(0, dash));
        List<String> w = new ArrayList<>(key.isEmpty() ? List.of() : List.of(key.split(" ")));
        while (w.size() > 1 && GENERIC_KEY_WORDS.contains(w.get(w.size() - 1))) {
            w.remove(w.size() - 1);
        }
        boolean distinctive = w.size() >= 2 || w.stream().anyMatch(x -> x.chars().anyMatch(Character::isDigit));
        return distinctive ? String.join(" ", w) : "";
    }

    private static String words(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /**
     * "Everything" for the safe failure: the whole profile, but not the work tasks or the former
     * employers' briefs. They are optional depth and run to hundreds of kilobytes together; a
     * question that needed one and did not get it stops with "facts are missing", which is the
     * honest outcome.
     */
    static List<Section> withoutWorkTasks(List<Section> sections) {
        return sections.stream().filter(s -> !ProfileSnapshot.isDetail(s)).toList();
    }

    /**
     * How a run differs from the plain "write it or stop" one.
     *
     * @param proceed      the candidate saw the gaps and wants the topic anyway: the stop rule is off
     * @param replaceId    the existing topic this run rebuilds under the same id, or null
     * @param rebuildNotes the question section of that topic, so the rebuilt one answers the same question
     */
    record Mode(boolean proceed, String replaceId, String rebuildNotes) {
        static final Mode PLAIN = new Mode(false, null, "");
    }

    static String topic(String contract, TopicGenSpec spec, String provider, String model,
                        List<String> languages, Map<String, String> existing, List<Section> sections) {
        return topic(contract, spec, provider, model, languages, existing, sections, Mode.PLAIN);
    }

    /**
     * The prompt that writes the topic.
     *
     * @param contract   prompts/add-self-topic.md
     * @param model      the model id to record as {@code aiModel}, may be blank
     * @param languages  normalized content languages
     * @param existing   id to title of the {@code me} topics that already exist
     * @param sections   the profile sections chosen for this question
     */
    static String topic(String contract, TopicGenSpec spec, String provider, String model,
                        List<String> languages, Map<String, String> existing, List<Section> sections,
                        Mode mode) {
        StringBuilder sb = new StringBuilder(contract);
        sb.append("\n\n---\n\nINTERVIEW QUESTION TO PREPARE AN ANSWER TO:\n\n")
                .append(text(spec.question()))
                .append("\n\n---\n\nTOPIC METADATA TO SET IN topic.yaml:\n")
                .append("- aiProvider: ").append(provider).append("\n");
        if (model != null && !model.isBlank()) {
            sb.append("- aiModel: ").append(model.trim()).append("\n");
        }
        Integer difficulty = spec.difficulty();
        if (difficulty != null && difficulty >= 1 && difficulty <= 3) {
            sb.append("- difficulty: ").append(difficulty).append("\n");
        }
        if (text(spec.categoryId()).startsWith("me-")) {
            sb.append("- categoryId: ").append(text(spec.categoryId())).append("\n");
        }

        TopicPromptBuilder.appendLanguages(sb, languages);

        if (mode.proceed()) {
            sb.append("\n\n---\n\nPROCEED: the candidate was shown what the profile lacks for this question, ")
                    .append("answered what they could, and chose to have the topic written anyway. Follow ")
                    .append("\"When the run carries a PROCEED block\" of the contract: do not write ")
                    .append(SelfTopicGenerator.MISSING_FILE).append(", write the topic, and say plainly ")
                    .append("what is not known instead of filling it in.\n");
        }
        if (mode.replaceId() != null) {
            sb.append("\n\n---\n\nREBUILD: this run replaces the existing topic `").append(mode.replaceId())
                    .append("` with one written from the profile as it is now. The folder is gone; create ")
                    .append("`topics-private/").append(mode.replaceId()).append("/` again and use exactly ")
                    .append("this id. Answer the same question")
                    .append(text(mode.rebuildNotes()).isEmpty() ? ".\n"
                            : ", keeping its wordings:\n\n" + text(mode.rebuildNotes()) + "\n");
        }

        if (!existing.isEmpty()) {
            sb.append("\n\n---\n\nEXISTING TOPICS of this domain. Do NOT create a topic for a question ")
                    .append("one of these already answers: pick an id that is not in this list. You may ")
                    .append("link to one with `[label](topic:<id>)` where the answer leans on it.\n");
            existing.forEach((id, title) -> sb.append("- topic:").append(id).append(" — ").append(title).append("\n"));
        }

        sb.append("\n\n---\n\nPROFILE FACTS — the only source of facts about the candidate. These are ")
                .append("the sections of the profile chosen for this question; nothing outside them may ")
                .append("be stated as a fact.\n");
        for (Section s : sections) {
            sb.append("\n### [").append(s.source()).append("] ").append(s.heading()).append("\n\n")
                    .append(s.text()).append("\n");
        }

        // Named apart from the generic learner note: for this domain the note is
        // usually the answer the candidate gave in a real interview.
        LearnerNote.append(sb, spec.note(),
                "notes from the interview this question came from: how it was asked, how the "
                        + "candidate answered, what was weak. Use them for the question's wordings "
                        + "and the candidate's voice; a fact found only here is NOT a profile fact");
        return sb.toString();
    }

    /** The refs of {@code sections}, for a progress line. */
    static String refs(List<Section> sections) {
        List<String> refs = new ArrayList<>();
        sections.forEach(s -> refs.add(s.ref()));
        return String.join(", ", refs);
    }

    private static String text(String s) {
        return s == null ? "" : s.trim();
    }
}
