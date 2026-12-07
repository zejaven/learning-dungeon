package com.interviewlearning.me;

import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.generation.GenerationService;
import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.me.ProfileSnapshot.Section;
import com.interviewlearning.progress.TopicProgressReset;
import com.interviewlearning.topics.TopicRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A {@code me} topic generation with the AI replaced by a step that writes
 * files: what is kept, what is thrown away, and that nothing of it stays under
 * {@code topics/}.
 */
class SelfTopicGeneratorTest {

    private static final List<Section> PROFILE = List.of(
            new Section("P1", "candidate-profile.md", "Personal summary", "Six years of Java."),
            new Section("P2", "candidate-profile.md", "Career history › Acme", "2021 to 2024, Kafka."),
            new Section("S1", "screening-answers.md", "What are your salary expectations?", "SECRET-RANGE"));

    private static final TopicGenSpec SPEC = new TopicGenSpec("Tell me about yourself.", null, null, null,
            null, null, "claude", List.of("en"), "me", "I rambled for four minutes.");

    @TempDir
    Path repo;

    private SelfTopicGenerator generator;

    /** The topics whose progress was reset; the database is not touched. */
    private final List<String> resets = new ArrayList<>();
    /** Makes the reset fail, as a database that is down would. */
    private boolean resetFails;

    @BeforeEach
    void setUp() throws IOException {
        Files.createDirectories(repo.resolve("topics/hashmap"));
        RepoPaths paths = new RepoPaths(repo.toString());
        TopicProgressReset reset = new TopicProgressReset(null) {
            @Override
            public void forget(String topicId) {
                if (resetFails) {
                    throw new IllegalStateException("database is down");
                }
                resets.add(topicId);
            }
        };
        // run() needs the two roots and the topic loader; the AI is the fake below.
        generator = new SelfTopicGenerator(null, null, paths, new TopicRepository(paths), null, null, null, null,
                null, reset, null, null);
    }

    /** The AI: its file-writing run is {@code writes}, and it may be stopped during it. */
    private final class FakeAi implements GenerationService.Steps {
        final Write writes;
        final List<String> prompts = new ArrayList<>();
        final List<String> said = new ArrayList<>();
        boolean stopDuringRun;
        boolean fails;
        private boolean cancelled;

        FakeAi(Write writes) {
            this.writes = writes;
        }

        @Override
        public boolean ai(String prompt) {
            prompts.add(prompt);
            try {
                writes.run();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            cancelled = stopDuringRun;
            return !fails && !cancelled;
        }

        @Override
        public void say(String message) {
            said.add(message);
        }

        @Override
        public boolean cancelled() {
            return cancelled;
        }
    }

    private interface Write {
        void run() throws IOException;
    }

    private String run(FakeAi ai, String pickerAnswer) throws IOException {
        return generator.run(SPEC, "CONTRACT", "claude", "model-x", List.of("en"), PROFILE, ai, p -> pickerAnswer);
    }

    @Test
    void aTopicIsCreatedInThePrivateRootFromThePickedSectionsOnly() throws IOException {
        FakeAi ai = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));

        assertEquals("me-intro", run(ai, "P1, P2"));

        assertTrue(Files.isRegularFile(repo.resolve("topics-private/me-intro/topic.yaml")));
        String prompt = ai.prompts.get(0);
        assertTrue(prompt.startsWith("CONTRACT"), prompt);
        assertTrue(prompt.contains("Tell me about yourself."), prompt);
        assertTrue(prompt.contains("2021 to 2024, Kafka."), prompt);
        assertTrue(prompt.contains("I rambled for four minutes."), prompt);
        assertTrue(prompt.contains("languages: [en]"), prompt);
        // The salary answer was not picked, so it never reaches the run.
        assertFalse(prompt.contains("SECRET-RANGE"), prompt);
        assertTrue(ai.said.contains("Using 2 of 3 profile sections: P1, P2."), ai.said.toString());
    }

    @Test
    void aPickerThatAnswersNothingUsefulSendsTheWholeProfile() throws IOException {
        FakeAi ai = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));

        run(ai, "I cannot help with that.");

        assertTrue(ai.prompts.get(0).contains("SECRET-RANGE"));
    }

    @Test
    void missingFactsEndTheRunWithTheListAndLeaveNothingBehind() throws IOException {
        FakeAi ai = new FakeAi(() -> {
            // Even a half-written folder next to the list must not survive.
            topic("topics-private/me-salary", "me-salary", "me");
            write("topics-private/.missing.md", "- Your expected salary range — Screening answers\n");
        });

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> run(ai, "P1"));

        assertTrue(e.getMessage().contains("the profile lacks facts"), e.getMessage());
        assertTrue(e.getMessage().endsWith("- Your expected salary range — Screening answers"), e.getMessage());
        assertEquals(List.of(), children("topics-private"));
    }

    @Test
    void aStaleMissingListFromAKilledRunDoesNotStopTheNextOne() throws IOException {
        write("topics-private/.missing.md", "- old\n");
        FakeAi ai = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));

        assertEquals("me-intro", run(ai, "P1"));
    }

    @Test
    void aTopicWrittenUnderTopicsIsMovedToThePrivateRoot() throws IOException {
        FakeAi ai = new FakeAi(() -> {
            topic("topics/me-intro", "me-intro", "me");
            // Another generation's technical topic appearing meanwhile is not ours to move.
            topic("topics/retries", "retries", "java");
        });

        assertEquals("me-intro", run(ai, "P1"));

        assertEquals(List.of("hashmap", "retries"), children("topics"));
        assertEquals(List.of("me-intro"), children("topics-private"));
        assertTrue(ai.said.stream().anyMatch(s -> s.contains("moved it to topics-private/")), ai.said.toString());
    }

    @Test
    void stoppingDeletesWhatTheRunHadWritten() throws IOException {
        FakeAi ai = new FakeAi(() -> topic("topics/me-intro", "me-intro", "me"));
        ai.stopDuringRun = true;

        assertThrows(IllegalStateException.class, () -> run(ai, "P1"));

        assertEquals(List.of("hashmap"), children("topics"));
        assertEquals(List.of(), children("topics-private"));
    }

    @Test
    void aFailedRunLeavesNothing() throws IOException {
        FakeAi ai = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));
        ai.fails = true;

        assertThrows(IllegalStateException.class, () -> run(ai, "P1"));

        assertEquals(List.of(), children("topics-private"));
    }

    @Test
    void aTopicThatBreaksTheContractIsDiscardedWithTheReasons() throws IOException {
        FakeAi ai = new FakeAi(() -> {
            topic("topics-private/me-intro", "me-intro", "java");
            Files.delete(repo.resolve("topics-private/me-intro/explanation.en.md"));
        });

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> run(ai, "P1"));

        assertTrue(e.getMessage().contains("domainId must be me"), e.getMessage());
        assertTrue(e.getMessage().contains("explanation.en.md is missing or empty"), e.getMessage());
        assertEquals(List.of(), children("topics-private"));
    }

    @Test
    void aRunThatCreatesNothingIsAnErrorNotASilentSuccess() {
        FakeAi ai = new FakeAi(() -> { });

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> run(ai, "P1"));

        assertTrue(e.getMessage().contains("without creating a topic"), e.getMessage());
    }

    @Test
    void theExistingTopicsOfTheDomainAreNamedSoAQuestionIsNotAnsweredTwice() throws IOException {
        topic("topics-private/me-why-nz", "me-why-nz", "me");
        FakeAi ai = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));

        run(ai, "P1");

        assertTrue(ai.prompts.get(0).contains("- topic:me-why-nz — me-why-nz"), ai.prompts.get(0));
        assertFalse(ai.prompts.get(0).contains("topic:hashmap"), ai.prompts.get(0));
    }

    @Test
    void thePickerSeesHeadingsButNoContent() {
        String picker = SelfTopicPrompts.picker(SPEC, PROFILE);

        assertTrue(picker.contains("S1 — What are your salary expectations?"), picker);
        assertTrue(picker.contains("Tell me about yourself."), picker);
        assertFalse(picker.contains("SECRET-RANGE"), picker);
        assertFalse(picker.contains("Kafka"), picker);
        assertEquals(List.of("P2", "S1"), SelfTopicPrompts.picked(PROFILE, "S1, P2 and P9").stream()
                .map(Section::ref).toList());
    }

    @Test
    void thePromptCarriesTheMetadataTheTopicMustRecord() {
        String prompt = SelfTopicPrompts.topic("CONTRACT", SPEC, "codex", "gpt-x", List.of("en", "ru"),
                Map.of(), PROFILE.subList(0, 1));

        assertTrue(prompt.contains("- aiProvider: codex\n- aiModel: gpt-x\n"), prompt);
        assertTrue(prompt.contains("languages: [en, ru]"), prompt);
        assertTrue(prompt.contains("### [candidate-profile.md] Personal summary\n\nSix years of Java."), prompt);
        // The note comes last, after the facts, and is marked as not being one.
        assertTrue(prompt.indexOf("THE LEARNER ASKS FOR") > prompt.indexOf("PROFILE FACTS"), prompt);
        assertTrue(prompt.contains("a fact found only here is NOT a profile fact"), prompt);
    }

    private String rebuild(FakeAi ai, String id) throws IOException {
        return generator.run(SPEC, "CONTRACT", "claude", "model-x", List.of("en"), PROFILE, ai, p -> "P1",
                new SelfTopicGenerator.Options(true, List.of(), List.of(), id));
    }

    @Test
    void aRebuildReplacesTheTopicUnderTheSameIdAndKeepsItsQuestion() throws IOException {
        topic("topics-private/me-intro", "me-intro", "me");
        write("topics-private/me-intro/learning-atoms.json", "OLD LESSON");
        FakeAi ai = new FakeAi(() -> {
            // The old folder is out of the way while the AI writes.
            assertFalse(Files.exists(repo.resolve("topics-private/me-intro")));
            topic("topics-private/me-intro", "me-intro", "me");
            write("topics-private/me-intro/explanation.en.md", "## The question\n\nNEW\n");
        });

        assertEquals("me-intro", rebuild(ai, "me-intro"));

        assertEquals(List.of("me-intro"), children("topics-private"));
        assertTrue(Files.readString(repo.resolve("topics-private/me-intro/explanation.en.md")).contains("NEW"));
        // The lesson belonged to the old answer.
        assertFalse(Files.exists(repo.resolve("topics-private/me-intro/learning-atoms.json")));
        String prompt = ai.prompts.get(0);
        assertTrue(prompt.contains("REBUILD: this run replaces the existing topic `me-intro`"), prompt);
        assertTrue(prompt.contains("PROCEED:"), prompt);
        // The topic being rebuilt is not an "existing topic" to steer clear of.
        assertFalse(prompt.contains("- topic:me-intro"), prompt);
        // What was passed against the old answer does not carry over to the new one.
        assertEquals(List.of("me-intro"), resets);
    }

    @Test
    void aRebuildWhoseProgressResetFailsPutsTheOldTopicBack() throws IOException {
        topic("topics-private/me-intro", "me-intro", "me");
        write("topics-private/me-intro/learning-atoms.json", "OLD LESSON");
        resetFails = true;
        FakeAi ai = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));

        assertThrows(IllegalStateException.class, () -> rebuild(ai, "me-intro"));

        assertEquals("OLD LESSON", Files.readString(repo.resolve("topics-private/me-intro/learning-atoms.json")));
        assertEquals(List.of("me-intro"), children("topics-private"));
    }

    @Test
    void aCompanyTopicWrittenMeanwhileIsNeitherCountedNorDeleted() throws IOException {
        // A company run writing into the same root while this one runs.
        FakeAi ai = new FakeAi(() -> {
            topic("topics-private/me-intro", "me-intro", "me");
            topic("topics-private/company-acme", "company-acme", "company");
        });
        assertEquals("me-intro", run(ai, "P1"));

        // And when this run fails, only its own folder goes.
        FakeAi failing = new FakeAi(() -> {
            topic("topics-private/me-salary", "me-salary", "me");
            topic("topics-private/company-globex", "company-globex", "company");
        });
        failing.fails = true;
        assertThrows(IllegalStateException.class, () -> run(failing, "P1"));

        assertEquals(List.of("company-acme", "company-globex", "me-intro"), children("topics-private"));
    }

    @Test
    void aRebuildThatFailsInAnyWayLeavesTheTopicAsItWas() throws IOException {
        topic("topics-private/me-intro", "me-intro", "me");
        write("topics-private/me-intro/learning-atoms.json", "OLD LESSON");

        FakeAi failing = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "java"));
        assertThrows(IllegalStateException.class, () -> rebuild(failing, "me-intro"));
        FakeAi otherId = new FakeAi(() -> topic("topics-private/me-other", "me-other", "me"));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> rebuild(otherId, "me-intro"));
        FakeAi stopped = new FakeAi(() -> { });
        stopped.stopDuringRun = true;
        assertThrows(IllegalStateException.class, () -> rebuild(stopped, "me-intro"));

        assertTrue(e.getMessage().contains("instead of rebuilding me-intro"), e.getMessage());
        assertEquals(List.of("me-intro"), children("topics-private"));
        // A failed rebuild keeps the progress of the topic it left as it was.
        assertEquals(List.of(), resets);
        assertEquals("OLD LESSON",
                Files.readString(repo.resolve("topics-private/me-intro/learning-atoms.json")));
    }

    @Test
    void aTopicSetAsideByAKilledRebuildIsPutBackByTheNextRun() throws IOException {
        topic("topics-private/.rebuild/me-old", "me-old", "me");
        FakeAi ai = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));

        run(ai, "P1");

        assertEquals(List.of("me-intro", "me-old"), children("topics-private"));
    }

    @Test
    void aTopicForACatalogueQuestionIsLinkedToItAndARebuildKeepsTheLink() throws IOException {
        TopicGenSpec fromCatalogue = new TopicGenSpec("Tell me about yourself.", "manual-7", null, null,
                null, null, "claude", List.of("en"), "me", null);
        FakeAi first = new FakeAi(() -> {
            topic("topics-private/me-intro", "me-intro", "me");
            // whatever the AI wrote there is not trusted
            write("topics-private/me-intro/topic.yaml", Files.readString(
                    repo.resolve("topics-private/me-intro/topic.yaml")) + "catalogId: something-else\n");
        });
        generator.run(fromCatalogue, "CONTRACT", "claude", "m", List.of("en"), PROFILE, first, p -> "P1",
                SelfTopicGenerator.Options.PLAIN);
        String yaml = Files.readString(repo.resolve("topics-private/me-intro/topic.yaml"));
        assertTrue(yaml.endsWith("catalogId: manual-7\n"), yaml);
        assertFalse(yaml.contains("something-else"), yaml);

        FakeAi again = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));
        rebuild(again, "me-intro");

        assertTrue(Files.readString(repo.resolve("topics-private/me-intro/topic.yaml"))
                .contains("catalogId: manual-7\n"));
        assertEquals(null, SelfTopicGenerator.catalogId("x: y\nid: evil"));
    }

    @Test
    void onlyAPrivateMeTopicCanBeRebuilt() throws IOException {
        FakeAi ai = new FakeAi(() -> { });

        assertThrows(IllegalStateException.class, () -> rebuild(ai, "hashmap"));
        assertThrows(IllegalStateException.class, () -> rebuild(ai, "me-missing"));
        assertThrows(IllegalStateException.class, () -> rebuild(ai, "me-../../x"));
        assertTrue(ai.prompts.isEmpty());
    }

    @Test
    void sectionsChosenByTheGapsStepAreUsedWithoutPickingAgain() throws IOException {
        FakeAi ai = new FakeAi(() -> topic("topics-private/me-intro", "me-intro", "me"));

        generator.run(SPEC, "CONTRACT", "claude", "model-x", List.of("en"), PROFILE, ai,
                p -> {
                    throw new AssertionError("the picker must not run");
                }, new SelfTopicGenerator.Options(true, List.of("P2"), List.of("S1"), null));

        assertTrue(ai.said.contains("Using 2 of 3 profile sections: P2, S1."), ai.said.toString());
    }

    private void topic(String dir, String id, String domainId) throws IOException {
        write(dir + "/topic.yaml", "id: " + id + "\ndomainId: " + domainId + "\nlanguages: [en]\ntitle: " + id
                + "\ncategory: Introduction\ntype: THEORY\nmode: theory\ncategoryId: me-intro\n"
                + "missionsFile: quiz.yaml\n");
        write(dir + "/explanation.en.md", "## The question\n\nTell me about yourself.\n");
        write(dir + "/quiz.yaml", "bossFight:\n  - id: main\n    en: Tell me about yourself.\n");
    }

    private void write(String path, String text) throws IOException {
        Path p = repo.resolve(path);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text, StandardCharsets.UTF_8);
    }

    private List<String> children(String dir) throws IOException {
        try (Stream<Path> s = Files.list(repo.resolve(dir))) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }
}
