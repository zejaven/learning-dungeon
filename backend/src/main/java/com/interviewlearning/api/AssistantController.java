package com.interviewlearning.api;

import com.interviewlearning.ai.AiCliService;
import com.interviewlearning.ai.AiTask;
import com.interviewlearning.lang.ContentLanguages;
import com.interviewlearning.topics.PrivateDomains;
import com.interviewlearning.topics.TopicDtos.TopicDetail;
import com.interviewlearning.topics.TopicRepository;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.Optional;

/**
 * Streams an answer from the selected AI provider to a question about the current topic.
 * Read-only: no file-editing permissions are granted.
 */
@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    private final AiCliService ai;
    private final TopicRepository topics;

    public AssistantController(AiCliService ai,
                              TopicRepository topics) {
        this.ai = ai;
        this.topics = topics;
    }

    /**
     * Domain-specific wording for the mentor/grader prompts, keyed by
     * {@link TopicDetail#domainId()}. Unknown domains fall back to a neutral
     * voice; no topic at all keeps the historical Java voice.
     *
     * <p>{@code rubric} is null for a knowledge domain, graded by the shared
     * rules: the reference only verifies facts and is not a checklist. A domain
     * that sets it is graded by its own rules instead ({@link #SELF_RUBRIC}).
     */
    private record DomainVoice(String mentorRole, String graderIntro, String termsExample, String rubric) {
        DomainVoice(String mentorRole, String graderIntro, String termsExample) {
            this(mentorRole, graderIntro, termsExample, null);
        }
    }

    /** A spoken answer is paced, not counted: this turns its word count into seconds for the grader. */
    static final int SPOKEN_WORDS_PER_MINUTE = 140;

    /**
     * How an answer ABOUT THE CANDIDATE is graded. The opposite of the technical
     * rule in one respect: here the reference is the candidate's own prepared
     * answer, so leaving its key facts out costs points, and a fact that disagrees
     * with it is wrong however plausible it sounds.
     */
    private static final String SELF_RUBRIC =
            "Judge the answer as it would land in a real screening call. The reference "
                    + "material below is the candidate's OWN prepared answer and the facts of "
                    + "their profile: it is the ground truth about this person.\n"
                    + "- Facts: every date, employer, role, technology, number and name in the "
                    + "answer must agree with the reference. A fact that contradicts it is an "
                    + "error. A fact the reference does not contain is unverified: point it "
                    + "out, do not reward it.\n"
                    + "- Key facts: the ones the reference lists for THIS question should be in "
                    + "the answer; leaving them out costs points.\n"
                    + "- Structure: a clear line from start to finish. A behavioural question "
                    + "('tell me about a time...') follows STAR: situation, task, action, result.\n"
                    + "- Length: a spoken answer of 60 to 120 seconds. The measured length is "
                    + "given after the answer; clearly shorter or longer costs points.\n"
                    + "- No filler: no generic claims that would fit any candidate, no repetition, "
                    + "no apologising.\n"
                    + "The wording need not match the reference: a different answer that is true, "
                    + "structured and the right length is a good answer.\n\n"
                    + "Grade from 0 to 10: 0 = empty or contradicts the facts, 6 = the facts are "
                    + "right and the question is answered but structure or length is off, 10 = "
                    + "accurate, structured, the right length, ready to say on a call.\n"
                    + "Your VERY FIRST line must be exactly `SCORE: <n>/10` where <n> is a single "
                    + "integer from 0 to 10. Then a blank line, then a short, specific review: "
                    + "which facts were right, which were wrong or missing, what to change in "
                    + "structure and length, and one sentence of the answer rewritten better. "
                    + "Do not create or edit files.\n";

    private static final Map<String, DomainVoice> VOICES = Map.of(
            "java", new DomainVoice(
                    "concise, friendly Java interview mentor",
                    "You are a strict but fair Java technical interviewer grading a "
                            + "candidate's answer to ONE specific interview question. ",
                    "Java, HashMap, hashCode"),
            "ndm", new DomainVoice(
                    "concise, friendly mentor for a Network Design and Management course",
                    "You are a strict but fair examiner in a Network Design and Management "
                            + "course grading a student's answer to ONE specific discussion question. ",
                    "OSPF, TCAM, leaf-spine"),
            "qa", new DomainVoice(
                    "concise, friendly QA interview mentor",
                    "You are a strict but fair QA technical interviewer grading a "
                            + "candidate's answer to ONE specific interview question. ",
                    "test case, severity, regression"),
            PrivateDomains.ME, new DomainVoice(
                    "concise, friendly interview coach who helps a candidate talk about "
                            + "their own experience",
                    "You are an experienced recruiter and hiring manager grading a candidate's "
                            + "spoken answer to ONE interview question about themselves. ",
                    "STAR, Spring Boot, CI/CD",
                    SELF_RUBRIC));

    private static final DomainVoice GENERIC_VOICE = new DomainVoice(
            "concise, friendly technical mentor",
            "You are a strict but fair technical interviewer grading a "
                    + "candidate's answer to ONE specific question. ",
            "HTTP, JSON");

    private static DomainVoice voiceFor(Optional<TopicDetail> topic) {
        return topic.map(t -> VOICES.getOrDefault(t.domainId(), GENERIC_VOICE))
                .orElse(VOICES.get("java"));
    }

    public record AskRequest(String topicId, String question, String code, String lang, String provider) {
    }

    @PostMapping(value = "/ask", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter ask(@RequestBody AskRequest request) {
        return ai.stream(request.provider(), buildPrompt(request), AiTask.ASSISTANT);
    }

    public record EvaluateRequest(String topicId, String question, String answer, String lang, String provider) {
    }

    /**
     * Grades the user's spoken answer to one boss-fight interview question, using
     * the topic theory as ground truth. The reply starts with a machine-readable
     * {@code SCORE: <n>/10} line the frontend parses into a badge.
     */
    @PostMapping(value = "/evaluate", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter evaluate(@RequestBody EvaluateRequest request) {
        return ai.stream(request.provider(), buildEvaluationPrompt(request), AiTask.EVALUATE);
    }

    private String buildPrompt(AskRequest request) {
        Optional<TopicDetail> topic = request.topicId() == null
                ? Optional.empty()
                : topics.getTopic(request.topicId());
        String lang = replyLanguage(request.lang());
        DomainVoice voice = voiceFor(topic);

        StringBuilder sb = new StringBuilder();
        sb.append("You are a ").append(voice.mentorRole()).append(". ");
        sb.append("Answer the user's question directly and practically, with a short ")
                .append("interview-ready explanation and a tiny example if helpful. ")
                .append("Do not create or edit any files; just answer in text. ");
        sb.append("Reply in ").append(ContentLanguages.englishName(lang))
                .append(", but keep code, identifiers and technical terms like ")
                .append(voice.termsExample()).append(" in their original form.\n\n");

        topic.ifPresent(t -> {
            sb.append("Current topic: ").append(t.title().label(lang))
                    .append(" (").append(t.category().label(lang)).append(").\n\n");
            appendReference(sb, "Topic reference material", t, lang);
        });

        if (request.code() != null && !request.code().isBlank()) {
            sb.append("The user is currently looking at this code:\n```java\n")
                    .append(request.code()).append("\n```\n\n");
        }

        sb.append("Question: ").append(request.question() == null ? "" : request.question());
        return sb.toString();
    }

    String buildEvaluationPrompt(EvaluateRequest request) {
        Optional<TopicDetail> topic = request.topicId() == null
                ? Optional.empty()
                : topics.getTopic(request.topicId());
        String lang = replyLanguage(request.lang());
        DomainVoice voice = voiceFor(topic);

        StringBuilder sb = new StringBuilder();
        sb.append(voice.graderIntro());
        if (voice.rubric() != null) {
            sb.append(voice.rubric());
        } else {
            appendKnowledgeRubric(sb);
        }
        sb.append("Write the explanation in ").append(ContentLanguages.englishName(lang))
                .append(", but keep code, identifiers and technical terms like ")
                .append(voice.termsExample()).append(" in their original form. ")
                .append("The SCORE line stays in English exactly as specified.\n\n");

        topic.ifPresent(t -> {
            sb.append("Topic: ").append(t.title().label(lang))
                    .append(" (").append(t.category().label(lang)).append(").\n\n");
            appendReference(sb, "Topic reference material (ground truth)", t, lang);
        });

        String answer = request.answer() == null ? "" : request.answer().trim();
        sb.append("Interview question:\n")
                .append(request.question() == null ? "" : request.question().trim())
                .append("\n\n");
        sb.append("Candidate's answer:\n").append(answer).append("\n");
        if (voice.rubric() != null) {
            int words = answer.isEmpty() ? 0 : answer.split("\\s+").length;
            sb.append("\nMeasured length of the answer: ").append(words).append(" words, about ")
                    .append(Math.round(words * 60.0 / SPOKEN_WORDS_PER_MINUTE))
                    .append(" seconds when spoken at ").append(SPOKEN_WORDS_PER_MINUTE)
                    .append(" words per minute.\n");
        }
        return sb.toString();
    }

    /** The rules of a knowledge domain: the reference verifies facts, it is not a checklist. */
    private static void appendKnowledgeRubric(StringBuilder sb) {
        sb.append("Judge ONLY ")
                .append("how well the answer addresses THAT question as asked. The topic ")
                .append("reference material below is provided so you can verify factual ")
                .append("correctness — it is NOT a checklist the candidate must cover. Do ")
                .append("NOT lower the score for omitting facts that belong to the broader ")
                .append("topic but fall outside the scope of THIS question.\n\n");
        sb.append("Grade the answer from 0 to 10 based on the question asked: 0 = empty or ")
                .append("wrong, 6 = correct core, 10 = correct, precise and complete FOR ")
                .append("THIS QUESTION — a concise answer that fully and accurately addresses ")
                .append("the question earns a 10 even if it never mentions adjacent topics.\n");
        sb.append("Derive the score from in-scope content only. You MAY add an optional ")
                .append("extras section with related points for the candidate's broader ")
                .append("learning, but it MUST NOT affect the score and must be clearly ")
                .append("marked as optional, not as a gap.\n");
        sb.append("Your VERY FIRST line must be exactly `SCORE: <n>/10` where <n> is a ")
                .append("single integer from 0 to 10. Then a blank line, then a short, ")
                .append("specific explanation: what was correct, what was wrong or missing ")
                .append("WITHIN THE SCOPE of the question, and — only if relevant — an ")
                .append("optional extras note. Do not create or edit files.\n");
    }

    /** The requested reply language, or the default one when it is unknown. */
    private static String replyLanguage(String requested) {
        String lang = ContentLanguages.normalizeCode(requested);
        return lang == null ? ContentLanguages.defaultLanguage() : lang;
    }

    /**
     * Appends the topic's explanation in {@code lang}. A topic may not carry the
     * reply language (the QA domain has Russian-only topics), so fall back to a
     * language it does have and tell the model to answer in {@code lang} anyway.
     */
    private static void appendReference(StringBuilder sb, String heading, TopicDetail topic, String lang) {
        String explanation = topic.explanation().get(lang);
        if (explanation == null) {
            String source = topic.explanation().languages().stream().findFirst().orElse(null);
            if (source == null) {
                return;
            }
            explanation = topic.explanation().get(source);
            sb.append("(The reference material below is in ")
                    .append(ContentLanguages.englishName(source))
                    .append("; answer in ").append(ContentLanguages.englishName(lang))
                    .append(" anyway.)\n\n");
        }
        sb.append(heading).append(":\n").append(explanation).append("\n\n");
    }
}
