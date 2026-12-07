package com.interviewlearning.generation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The repair round around {@link MermaidCheck}, with the check and the AI faked. */
class DiagramRepairTest {

    @TempDir
    Path dir;

    /** Answers each check with the next prepared result. */
    private static final class FakeCheck extends MermaidCheck {
        final Deque<Result> results = new ArrayDeque<>();

        FakeCheck(Result... results) {
            super(null, null);
            this.results.addAll(List.of(results));
        }

        @Override
        public Result check(List<Path> paths) {
            return results.removeFirst();
        }
    }

    private static final class FakeSteps implements GenerationService.Steps {
        final List<String> prompts = new ArrayList<>();
        final Consumer<String> onAi;
        final boolean ok;

        FakeSteps(boolean ok, Consumer<String> onAi) {
            this.ok = ok;
            this.onAi = onAi;
        }

        @Override
        public boolean ai(String prompt) {
            prompts.add(prompt);
            onAi.accept(prompt);
            return ok;
        }

        @Override
        public void say(String message) {
        }
    }

    private MermaidCheck.Result broken(Path file) {
        return new MermaidCheck.Result(true, List.of(new MermaidCheck.Problem(file.toString(), "line 3",
                "Parse error on line 4:\ngot 'NEWLINE'", "sequenceDiagram\n  B->>B: x; COMMIT")), null);
    }

    private static MermaidCheck.Result clean() {
        return new MermaidCheck.Result(true, List.of(), null);
    }

    @Test
    void cleanDiagramsCostNoAiRun() throws IOException {
        FakeSteps steps = new FakeSteps(true, p -> { });
        String line = new DiagramRepair(new FakeCheck(clean())).run(List.of(dir), steps, () -> true);
        assertEquals("Diagrams: all parse.", line);
        assertTrue(steps.prompts.isEmpty());
    }

    @Test
    void anUnavailableCheckIsReportedNotFailed() throws IOException {
        FakeSteps steps = new FakeSteps(true, p -> { });
        String line = new DiagramRepair(new FakeCheck(new MermaidCheck.Result(false, List.of(), "no node")))
                .run(List.of(dir), steps, () -> true);
        assertEquals("Diagrams not checked: no node.", line);
        assertTrue(steps.prompts.isEmpty());
    }

    @Test
    void brokenDiagramsGetOneRepairRoundWithTheErrorAndTheSource() throws IOException {
        Path file = Files.writeString(dir.resolve("explanation.en.md"), "before");
        FakeSteps steps = new FakeSteps(true, p -> write(file, "after"));
        String line = new DiagramRepair(new FakeCheck(broken(file), clean())).run(List.of(dir), steps, () -> true);
        assertEquals("Diagrams: fixed 1 that did not parse.", line);
        assertEquals(1, steps.prompts.size());
        String prompt = steps.prompts.get(0);
        assertTrue(prompt.contains("FILE: " + file) && prompt.contains("got 'NEWLINE'")
                && prompt.contains("B->>B: x; COMMIT"), prompt);
        assertEquals("after", Files.readString(file));
    }

    @Test
    void whatTheRoundCouldNotFixIsNamed() throws IOException {
        Path file = Files.writeString(dir.resolve("explanation.en.md"), "before");
        FakeSteps steps = new FakeSteps(true, p -> write(file, "after"));
        String line = new DiagramRepair(new FakeCheck(broken(file), broken(file)))
                .run(List.of(dir), steps, () -> true);
        assertTrue(line.contains(DiagramRepair.STILL_BROKEN + ": explanation.en.md line 3"), line);
        assertEquals(1, steps.prompts.size(), "one round only");
    }

    @Test
    void aRoundThatBreaksTheFileIsRolledBack() throws IOException {
        Path file = Files.writeString(dir.resolve("learning-atoms.json"), "before");
        FakeSteps steps = new FakeSteps(true, p -> write(file, "not json"));
        String line = new DiagramRepair(new FakeCheck(broken(file))).run(List.of(dir), steps, () -> false);
        assertEquals("before", Files.readString(file));
        assertTrue(line.contains("rolled back") && line.contains(DiagramRepair.STILL_BROKEN), line);
    }

    @Test
    void aFailedRoundIsRolledBackToo() throws IOException {
        Path file = Files.writeString(dir.resolve("explanation.en.md"), "before");
        FakeSteps steps = new FakeSteps(false, p -> write(file, "half"));
        String line = new DiagramRepair(new FakeCheck(broken(file))).run(List.of(dir), steps, () -> true);
        assertEquals("before", Files.readString(file));
        assertFalse(line.contains("fixed 1"), line);
    }

    private static void write(Path file, String text) {
        try {
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
