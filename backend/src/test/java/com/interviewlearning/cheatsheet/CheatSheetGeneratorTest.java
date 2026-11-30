package com.interviewlearning.cheatsheet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.generation.GenerationService;
import com.interviewlearning.topics.TopicDtos.Localized;
import com.interviewlearning.topics.TopicDtos.TopicDetail;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The run after the AI wrote a sheet, with the AI replaced by steps that write the file. */
class CheatSheetGeneratorTest {

    private static final String EXPLANATION = "## HashMap\nBuckets and a load factor of 0.75.";
    private static final String OLD = "<!-- cheatsheet-source: 000000000000 -->\n\n## Old\n- a\n## Sheet\n- b\n";

    @TempDir
    Path root;

    private CheatSheetGenerator generator;
    private Path file;
    private Map<String, Path> outputs;

    @BeforeEach
    void setUp() throws IOException {
        generator = new CheatSheetGenerator(null, new RepoPaths(root.toString()), null, null, new ObjectMapper());
        file = root.resolve("topics").resolve("t").resolve(CheatSheetText.fileName("en"));
        Files.createDirectories(file.getParent());
        outputs = new LinkedHashMap<>(Map.of("en", file));
    }

    static TopicDetail topic(String domainId, String explanation) {
        Localized text = explanation == null ? Localized.empty() : Localized.ofSingle("en", explanation);
        return new TopicDetail("t", Localized.of("T"), Localized.of(""), "OTHER", Localized.of(""), List.of(),
                text, List.of(), "", List.of(), Localized.of(""), List.of(), "theory", List.of(), "Default",
                "claude", "", false, domainId, List.of("en"), false, false, false);
    }

    /** Each AI call writes the next content into the sheet file (null: the run fails). */
    private final class FakeSteps implements GenerationService.Steps {
        final Deque<String> writes = new ArrayDeque<>();
        final List<String> prompts = new ArrayList<>();
        boolean stopped;

        FakeSteps(String... contents) {
            writes.addAll(java.util.Arrays.asList(contents));
        }

        @Override
        public boolean ai(String prompt) {
            prompts.add(prompt);
            String content = writes.poll();
            if (content == null) {
                return false;
            }
            try {
                Files.writeString(file, content, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            return !stopped;
        }

        @Override
        public void say(String message) {
        }

        @Override
        public boolean cancelled() {
            return stopped;
        }
    }

    @Test
    void aGoodSheetIsKeptAndStampedWithItsSource() throws IOException {
        FakeSteps steps = new FakeSteps(CheatSheetTextTest.GOOD);
        String message = generator.run(topic("java", EXPLANATION), outputs, "prompt", steps);

        String written = Files.readString(file, StandardCharsets.UTF_8);
        assertEquals(CheatSheetText.sourceHash(EXPLANATION), CheatSheetText.sourceOf(written).orElseThrow());
        assertEquals(CheatSheetTextTest.GOOD.strip(), CheatSheetText.body(written).strip());
        assertTrue(message.startsWith("Cheat sheet written (en)"), message);
        assertEquals(1, steps.prompts.size());
    }

    @Test
    void aSheetThatBreaksTheShapeGetsOneRepairRound() throws IOException {
        FakeSteps steps = new FakeSteps("x".repeat(CheatSheetText.MAX_CHARS + 1), CheatSheetTextTest.GOOD);
        generator.run(topic("java", EXPLANATION), outputs, "prompt", steps);

        assertEquals(2, steps.prompts.size());
        assertTrue(steps.prompts.get(1).contains("limit is " + CheatSheetText.MAX_CHARS), steps.prompts.get(1));
        assertTrue(CheatSheetText.sourceOf(Files.readString(file)).isPresent());
    }

    @Test
    void aSheetStillBrokenAfterTheRepairPutsBackTheOldOne() throws IOException {
        Files.writeString(file, OLD, StandardCharsets.UTF_8);
        FakeSteps steps = new FakeSteps("## only one", "## still one");
        assertThrows(IllegalStateException.class,
                () -> generator.run(topic("java", EXPLANATION), outputs, "prompt", steps));
        assertEquals(OLD, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void aStoppedRunLeavesNoNewSheet() {
        FakeSteps steps = new FakeSteps(CheatSheetTextTest.GOOD);
        steps.stopped = true;
        assertThrows(IllegalStateException.class,
                () -> generator.run(topic("java", EXPLANATION), outputs, "prompt", steps));
        assertFalse(Files.exists(file));
    }

    @Test
    void privateTopicsAndTopicsWithoutTheoryAreRefused() {
        assertNotNull(generator.refusal(topic("me", EXPLANATION)));
        assertNotNull(generator.refusal(topic("company", EXPLANATION)));
        assertNotNull(generator.refusal(topic("java", null)));
        assertNull(generator.refusal(topic("java", EXPLANATION)));
    }

    @Test
    void thePromptCarriesTheSourceTheNoteLastAndTheOutputPath() {
        String prompt = CheatSheetPrompt.build("CONTRACT", topic("java", EXPLANATION), List.of("en"),
                "- **Buckets** — An array.", "focus on resize", outputs);
        assertTrue(prompt.startsWith("CONTRACT"));
        assertTrue(prompt.contains(EXPLANATION));
        assertTrue(prompt.contains("- **Buckets** — An array."));
        assertTrue(prompt.indexOf("focus on resize") > prompt.indexOf(EXPLANATION));
        assertTrue(prompt.endsWith("- en: " + file.toAbsolutePath() + "\n"), prompt);
    }
}
