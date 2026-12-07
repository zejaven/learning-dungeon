package com.interviewlearning.generation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The topic job: AI run, then the diagram check of the folders it added. */
class TopicRunTest {

    @TempDir
    Path topics;

    private final List<List<Path>> checked = new ArrayList<>();

    private TopicRun topicRun() {
        MermaidCheck check = new MermaidCheck(null, null) {
            @Override
            public Result check(List<Path> paths) {
                checked.add(paths);
                return new Result(true, List.of(), null);
            }
        };
        return new TopicRun(null, new DiagramRepair(check));
    }

    private GenerationService.Steps steps(boolean ok, boolean[] cancelled) {
        return new GenerationService.Steps() {
            @Override
            public boolean ai(String prompt) {
                try {
                    Files.createDirectories(topics.resolve("new-topic"));
                    Files.writeString(topics.resolve("new-topic/explanation.en.md"), "x");
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                return ok;
            }

            @Override
            public void say(String message) {
            }

            @Override
            public boolean cancelled() {
                return cancelled[0];
            }
        };
    }

    private NewTopicDirs dirs() {
        return NewTopicDirs.snapshot(topics, "catalog:x", List::of);
    }

    @Test
    void theDiagramsOfTheAddedFolderAreChecked() throws IOException {
        String message = topicRun().run("p", dirs(), steps(true, new boolean[] {false}));
        assertEquals("Topic written: new-topic. Diagrams: all parse.", message);
        assertEquals(List.of(List.of(topics.resolve("new-topic"))), checked);
    }

    @Test
    void aStoppedRunDeletesTheFolderItWrote() {
        NewTopicDirs dirs = dirs();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> topicRun().run("p", dirs, steps(false, new boolean[] {true})));
        assertEquals(GenerationTask.STOPPED, e.getMessage());
        assertFalse(Files.exists(topics.resolve("new-topic")));
        assertTrue(checked.isEmpty());
    }

    @Test
    void aFailedRunKeepsWhatItWroteAndChecksNothing() {
        assertThrows(IllegalStateException.class,
                () -> topicRun().run("p", dirs(), steps(false, new boolean[] {false})));
        assertTrue(Files.exists(topics.resolve("new-topic")), "only a stop undoes a run");
        assertTrue(checked.isEmpty());
    }
}
