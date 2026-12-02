package com.interviewlearning.api;

import com.interviewlearning.api.AssistantController.EvaluateRequest;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.topics.TopicRepository;
import com.interviewlearning.voice.SpeechTiming;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The grader prompt follows the topic's domain: a knowledge domain treats the
 * reference as fact-checking material only, while {@code me} grades a spoken
 * answer about the candidate against their own prepared material, scoped to the
 * question asked and timed from the recording.
 */
class EvaluationPromptTest {

    private static final String MAIN = "How were you involved in the Stripe integration?";
    private static final String FOLLOW_UP = "What happens if a Stripe webhook arrives twice?";

    @TempDir
    Path repo;

    private AssistantController controller;

    @BeforeEach
    void setUp() throws IOException {
        topic("topics/hashmap", "hashmap", "java", "HashMap stores entries in buckets.");
        topic("topics-private/me-stripe", "me-stripe", "me", "Java developer at Acme, 2019 to 2024.");
        Files.writeString(repo.resolve("topics-private/me-stripe/quiz.yaml"),
                "bossFight:\n  - id: main\n    en: '" + MAIN + "'\n  - id: twice\n    en: '" + FOLLOW_UP + "'\n",
                StandardCharsets.UTF_8);
        // Building a prompt never touches the AI, so none is needed.
        controller = new AssistantController(null, new TopicRepository(new RepoPaths(repo.toString())));
    }

    private String grade(String question, String answer, SpeechTiming delivery) {
        return controller.buildEvaluationPrompt(
                new EvaluateRequest("me-stripe", question, answer, "en", null, delivery));
    }

    @Test
    void theMainQuestionIsGradedAgainstTheFullAnswerWithoutTurningItIntoAChecklist() {
        String prompt = grade(MAIN, "I owned the webhook side.", null);

        assertTrue(prompt.startsWith("You are an experienced recruiter and hiring manager"), prompt);
        assertTrue(prompt.contains("the candidate's OWN prepared material"), prompt);
        assertTrue(prompt.contains("This is the MAIN question"), prompt);
        assertTrue(prompt.contains("60 to 120 seconds"), prompt);
        assertTrue(prompt.contains("The reference is NOT a checklist"), prompt);
        // Where and when it happened is not what was asked.
        assertTrue(prompt.contains("Context nobody asked for (the employer, the job title, dates"), prompt);
        assertFalse(prompt.contains("leaving them out costs points"), prompt);
        assertTrue(prompt.contains("Java developer at Acme, 2019 to 2024."), prompt);
        assertTrue(prompt.contains("`SCORE: <n>/10`"), prompt);
    }

    @Test
    void aFollowUpIsGradedAgainstItsOwnShortAnswer() {
        String prompt = grade("  what happens if a Stripe   webhook arrives twice? ", "It is ignored.", null);

        assertTrue(prompt.contains("This is a FOLLOW-UP question"), prompt);
        assertTrue(prompt.contains("The main answer and its key facts are NOT what is asked here"), prompt);
        assertTrue(prompt.contains("do not suggest adding that context"), prompt);
        assertTrue(prompt.contains("20 to 60 seconds"), prompt);
        assertFalse(prompt.contains("60 to 120 seconds"), prompt);
    }

    @Test
    void aQuestionTheTopicDoesNotHaveIsTreatedAsTheMainOne() {
        assertTrue(grade("Tell me about yourself.", "Hi.", null).contains("This is the MAIN question"));
    }

    @Test
    void aTypedAnswerIsEstimatedAndCannotPass() {
        String answer = "word ".repeat(280).trim();
        String prompt = grade(MAIN, answer, null);

        // 280 words at 140 words per minute is two minutes.
        assertTrue(prompt.contains("This answer was TYPED, not spoken"), prompt);
        assertTrue(prompt.contains("280 words, about 120 seconds"), prompt);
        assertTrue(prompt.contains("give at most 5/10"), prompt);
    }

    @Test
    void anEmptyAnswerMeasuresAsNothing() {
        assertTrue(grade(MAIN, "  ", null).contains("0 words, about 0 seconds"));
    }

    @Test
    void aRecordedAnswerIsTimedWithItsPauses() {
        String answer = "word ".repeat(150).trim();
        // Spoken from 6 s to 96 s: 90 s, 100 words per minute; two pauses reach 3 s.
        SpeechTiming delivery = new SpeechTiming(98, 6, 96, List.of(1.2, 3.0, 8.4));
        String prompt = grade(MAIN, answer, delivery);

        assertTrue(prompt.contains("Measured from the recording: the answer took 90 seconds from the first "
                + "word to the last (150 words, 100 words per minute)."), prompt);
        assertTrue(prompt.contains("Silence before the first word: 6 s (a slow start)."), prompt);
        assertTrue(prompt.contains("Pauses of a second or more: 3, 13 s in total; 2 of 3 s or more, "
                + "the longest 8.4 s."), prompt);
        assertFalse(prompt.contains("TYPED"), prompt);
    }

    @Test
    void aFluentAnswerSaysSo() {
        String prompt = grade(FOLLOW_UP, "word ".repeat(60).trim(), new SpeechTiming(30, 1.5, 28, List.of(1.0)));

        assertTrue(prompt.contains("Silence before the first word: 1.5 s."), prompt);
        assertTrue(prompt.contains("Pauses of a second or more: 1, 1 s in total; none of 3 s or more."), prompt);
    }

    @Test
    void aKnowledgeDomainKeepsItsRulesAndIsNotTimed() {
        String prompt = controller.buildEvaluationPrompt(new EvaluateRequest(
                "hashmap", "How does HashMap work?", "Buckets.", "en", null, new SpeechTiming(10, 1, 9, List.of())));

        assertTrue(prompt.startsWith("You are a strict but fair Java technical interviewer"), prompt);
        assertTrue(prompt.contains("NOT a checklist"), prompt);
        assertTrue(prompt.contains("`SCORE: <n>/10`"), prompt);
        assertTrue(prompt.contains("HashMap stores entries in buckets."), prompt);
        assertFalse(prompt.contains("Measured"), prompt);
        assertFalse(prompt.contains("TYPED"), prompt);
        assertFalse(prompt.contains("STAR"), prompt);
    }

    @Test
    void aFormerEmployerIsGradedByAnInterviewerElsewhereNotByTheCompanyItself() throws IOException {
        topic("topics-private/company-acme", "company-acme", "company", "Acme files tax returns.");
        topic("topics-private/company-initech", "company-initech", "company", "Initech makes TPS reports.");
        Files.writeString(repo.resolve("topics-private/company-initech/topic.yaml"),
                "categoryId: company-former-employers\n", StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.APPEND);

        String prospective = controller.buildEvaluationPrompt(
                new EvaluateRequest("company-acme", "What do you know about Acme?", "You file taxes.", "en", null, null));
        String former = controller.buildEvaluationPrompt(
                new EvaluateRequest("company-initech", "What does Initech do?", "It makes TPS reports.", "en", null,
                        null));

        assertTrue(prospective.startsWith("You are an interviewer at the company"), prospective);
        assertTrue(former.startsWith("You are an interviewer at ANOTHER company"), former);
        assertTrue(former.contains("third person"), former);
    }

    private void topic(String dir, String id, String domainId, String explanation) throws IOException {
        Path folder = repo.resolve(dir);
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("topic.yaml"),
                "id: " + id + "\nlanguages: [en]\ntitle: " + id + "\ncategory: Test\ndomainId: " + domainId
                        + "\nmode: theory\nmissionsFile: quiz.yaml\n",
                StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("explanation.en.md"), explanation + "\n", StandardCharsets.UTF_8);
    }
}
