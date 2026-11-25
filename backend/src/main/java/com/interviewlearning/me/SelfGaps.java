package com.interviewlearning.me;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.me.ProfileSnapshot.Section;

import java.util.ArrayList;
import java.util.List;

/**
 * The step before a {@code me} topic is written: which facts the answer needs
 * and the profile does not have. They are shown to the candidate, who answers
 * what they can and has the topic written either way.
 *
 * <p>A gap may carry a suggestion: a likely answer the profile gives real
 * grounds for, for the candidate to confirm, correct or reject. It is never
 * used unless they accept it, and then only as an approximate fact.
 */
public final class SelfGaps {

    private SelfGaps() {
    }

    static final int MAX_GAPS = 8;
    static final int MAX_QUESTION = 400;
    static final int MAX_WHY = 300;
    static final int MAX_SUGGESTION = 600;

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * @param question   the missing fact, as a question the candidate can answer from memory
     * @param why        which part of the interview question needs it
     * @param required   the answer is thin without it (as opposed to a nice-to-have)
     * @param suggestion a likely answer, or blank when the profile gives no grounds for one
     * @param basis      what in the profile the suggestion rests on
     */
    public record Gap(String question, String why, boolean required, String suggestion, String basis) {
    }

    /** @param readable false when the AI's reply could not be read: the gaps are then unknown, not absent */
    public record Result(List<Gap> gaps, boolean readable) {
    }

    /**
     * @param uiLanguage   the language to ask the candidate in ({@code en}, {@code ru})
     * @param rebuildNotes for a rebuild, the question section of the topic being replaced; else blank
     */
    static String prompt(TopicGenSpec spec, List<Section> sections, String uiLanguage, String rebuildNotes) {
        StringBuilder sb = new StringBuilder();
        sb.append("A candidate is preparing a spoken answer to an interview question about themselves. ")
                .append("The answer may state only facts found in the PROFILE FACTS below. Before it is ")
                .append("written, find what is missing, so the candidate can be asked.\n\n")
                .append("Break the question, and the follow-ups an interviewer would ask next, into what ")
                .append("they actually ask. A part is answered only by a statement about what THE ")
                .append("CANDIDATE did, decided or measured. These do not answer a part: a name without ")
                .append("the substance (\"idempotent finalization\" does not say HOW); what a product or ")
                .append("technology does for everyone; what is typical for such a project; anything ")
                .append("inferred from a job title.\n\n")
                .append("List the gaps, most important first, at most ").append(MAX_GAPS).append(":\n")
                .append("- `question`: the missing fact as ONE question the candidate can answer from ")
                .append("memory, naming the job or project it belongs to. Concrete: \"How many people ")
                .append("worked on the payments integration, and which part was yours?\", not \"more ")
                .append("detail on experience\".\n")
                .append("- `why`: the part of the interview question that needs it, in a few words.\n")
                .append("- `required`: true when the answer would be thin or generic without it; false ")
                .append("for a detail that would only make a good answer better.\n")
                .append("- `suggestion`: your best reading of the likely answer, written in the first ")
                .append("person as a sentence the candidate can confirm, correct or reject. The ")
                .append("candidate often does not remember, and recognising an answer is easier than ")
                .append("recalling it, so offer one whenever the facts POINT to an answer, even if they ")
                .append("do not prove it: what the described code does or visibly lacks, the order and ")
                .append("dates of the work, who else is named, what the task was followed by, what a ")
                .append("design decision implies about its reason. Null only when the facts point ")
                .append("nowhere. Never suggest a number, a metric or a business result the facts do ")
                .append("not contain: a guessed figure is worse than none.\n")
                .append("- `basis`: for a suggestion, what in the profile it rests on, in one line. A ")
                .append("suggestion without a basis is discarded.\n\n")
                .append("Do not list a fact the profile already states. Sections from \"")
                .append(SelfAnswers.SOURCE).append("\" are what the candidate was asked before: never ")
                .append("ask again for something answered there, or marked there as not known.\n")
                .append("If nothing is missing, answer with an empty list.\n\n")
                .append("Write `question`, `why`, `suggestion` and `basis` in ")
                .append("ru".equalsIgnoreCase(uiLanguage) ? "Russian" : "English")
                .append("; keep names of technologies, companies and task keys as they are.\n\n")
                .append("Reply with ONE JSON object and nothing else. Do not create or edit files.\n")
                .append("{\"gaps\":[{\"question\":\"...\",\"why\":\"...\",\"required\":true,")
                .append("\"suggestion\":null,\"basis\":null}]}\n\n")
                .append("INTERVIEW QUESTION:\n").append(text(spec.question())).append("\n");
        if (!text(spec.note()).isEmpty()) {
            sb.append("\nNOTES ON THE QUESTION (how it was asked and answered before; a fact found only ")
                    .append("here is NOT a profile fact):\n").append(text(spec.note())).append("\n");
        }
        if (!text(rebuildNotes).isEmpty()) {
            sb.append("\nTHE QUESTION AND ITS OTHER WORDINGS, from the topic this one replaces:\n")
                    .append(text(rebuildNotes)).append("\n");
        }
        sb.append("\nPROFILE FACTS:\n");
        for (Section s : sections) {
            sb.append("\n### [").append(s.source()).append("] ").append(s.heading()).append("\n\n")
                    .append(s.text()).append("\n");
        }
        return sb.toString();
    }

    /**
     * Reads the reply. Everything in it is bounded, and a suggestion without a
     * basis is dropped: an ungrounded guess is exactly what must not reach the
     * candidate looking like a finding.
     */
    static Result parse(String reply) {
        String text = reply == null ? "" : reply;
        int from = text.indexOf('{');
        int to = text.lastIndexOf('}');
        if (from < 0 || to <= from) {
            return new Result(List.of(), false);
        }
        JsonNode list;
        try {
            list = JSON.readTree(text.substring(from, to + 1)).path("gaps");
        } catch (Exception e) {
            return new Result(List.of(), false);
        }
        if (!list.isArray()) {
            return new Result(List.of(), false);
        }
        List<Gap> gaps = new ArrayList<>();
        for (JsonNode n : list) {
            if (gaps.size() == MAX_GAPS) {
                break;
            }
            String question = cut(n.path("question").asText(""), MAX_QUESTION);
            if (question.isEmpty()) {
                continue;
            }
            String suggestion = cut(textOrEmpty(n.path("suggestion")), MAX_SUGGESTION);
            String basis = cut(textOrEmpty(n.path("basis")), MAX_WHY);
            if (basis.isEmpty()) {
                suggestion = "";
            }
            gaps.add(new Gap(question, cut(textOrEmpty(n.path("why")), MAX_WHY),
                    n.path("required").asBoolean(false), suggestion, suggestion.isEmpty() ? "" : basis));
        }
        return new Result(gaps, true);
    }

    private static String textOrEmpty(JsonNode n) {
        return n.isTextual() ? n.asText() : "";
    }

    private static String cut(String s, int max) {
        String t = s == null ? "" : s.strip();
        return t.length() <= max ? t : t.substring(0, max).stripTrailing();
    }

    private static String text(String s) {
        return s == null ? "" : s.trim();
    }
}
