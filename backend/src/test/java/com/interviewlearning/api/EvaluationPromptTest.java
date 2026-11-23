package com.interviewlearning.api;

import com.interviewlearning.api.AssistantController.EvaluateRequest;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.topics.TopicRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The grader prompt follows the topic's domain: a knowledge domain treats the
 * reference as fact-checking material only, while {@code me} grades a spoken
 * answer about the candidate against their own prepared one.
 */
class EvaluationPromptTest {

    @TempDir
    Path repo;

    private AssistantController controller;

    @BeforeEach
    void setUp() throws IOException {
        topic("topics/hashmap", "hashmap", "java", "HashMap stores entries in buckets.");
        topic("topics-private/me-intro", "me-intro", "me", "Six years of Java at Acme, since 2019.");
        // Building a prompt never touches the AI, so none is needed.
        controller = new AssistantController(null, new TopicRepository(new RepoPaths(repo.toString())));
    }

    @Test
    void anAnswerAboutTheCandidateIsGradedAgainstTheirOwnReference() {
        String answer = "word ".repeat(280).trim();
        String prompt = controller.buildEvaluationPrompt(
                new EvaluateRequest("me-intro", "Tell me about yourself.", answer, "en", null));

        assertTrue(prompt.startsWith("You are an experienced recruiter and hiring manager"), prompt);
        assertTrue(prompt.contains("the candidate's OWN prepared answer"), prompt);
        assertTrue(prompt.contains("follows STAR"), prompt);
        assertTrue(prompt.contains("60 to 120 seconds"), prompt);
        assertTrue(prompt.contains("Six years of Java at Acme, since 2019."), prompt);
        // 280 words at 140 words per minute is two minutes.
        assertTrue(prompt.contains("Measured length of the answer: 280 words, about 120 seconds"), prompt);
        assertTrue(prompt.contains("`SCORE: <n>/10`"), prompt);
        assertFalse(prompt.contains("NOT a checklist"), prompt);
    }

    @Test
    void anEmptyAnswerMeasuresAsNothing() {
        String prompt = controller.buildEvaluationPrompt(
                new EvaluateRequest("me-intro", "Tell me about yourself.", "  ", "en", null));
        assertTrue(prompt.contains("Measured length of the answer: 0 words, about 0 seconds"), prompt);
    }

    @Test
    void aKnowledgeDomainKeepsItsRulesAndIsNotTimed() {
        String prompt = controller.buildEvaluationPrompt(
                new EvaluateRequest("hashmap", "How does HashMap work?", "Buckets.", "en", null));

        assertTrue(prompt.startsWith("You are a strict but fair Java technical interviewer"), prompt);
        assertTrue(prompt.contains("NOT a checklist"), prompt);
        assertTrue(prompt.contains("`SCORE: <n>/10`"), prompt);
        assertTrue(prompt.contains("HashMap stores entries in buckets."), prompt);
        assertFalse(prompt.contains("Measured length"), prompt);
        assertFalse(prompt.contains("STAR"), prompt);
    }

    private void topic(String dir, String id, String domainId, String explanation) throws IOException {
        Path folder = repo.resolve(dir);
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("topic.yaml"),
                "id: " + id + "\nlanguages: [en]\ntitle: " + id + "\ncategory: Test\ndomainId: " + domainId
                        + "\nmode: theory\n",
                StandardCharsets.UTF_8);
        Files.writeString(folder.resolve("explanation.en.md"), explanation + "\n", StandardCharsets.UTF_8);
    }
}
