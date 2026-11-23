package com.interviewlearning.me;

import com.interviewlearning.generation.LearnerNote;
import com.interviewlearning.generation.TopicPromptBuilder;
import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.me.ProfileSnapshot.Section;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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

    private static final Pattern REF = Pattern.compile("\\b[PRS]\\d+\\b");

    /**
     * The sections the picker named, in profile order. An answer naming no known
     * ref (a refusal, an error, prose) selects everything: sending too much is
     * the safe failure, sending nothing would stop the generation for no reason.
     */
    static List<Section> picked(List<Section> sections, String answer) {
        Set<String> refs = new LinkedHashSet<>();
        Matcher m = REF.matcher(answer == null ? "" : answer);
        while (m.find()) {
            refs.add(m.group());
        }
        List<Section> chosen = sections.stream().filter(s -> refs.contains(s.ref())).toList();
        return chosen.isEmpty() ? sections : chosen;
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
                        List<String> languages, Map<String, String> existing, List<Section> sections) {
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
