package com.interviewlearning.generation;

import com.interviewlearning.ai.AiTask;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * A generation of a topic of a public domain (the tree question, Add topic, bulk
 * theory): the AI writes the folder, then the diagrams it wrote are parsed and
 * the broken ones get one repair round ({@link DiagramRepair}). A job rather than
 * a single CLI run only for that second step; a stop still deletes the folders
 * the run added, as {@code onStopped} of a single run did.
 */
@Service
public class TopicRun {

    private final GenerationService generation;
    private final DiagramRepair diagrams;

    public TopicRun(GenerationService generation, DiagramRepair diagrams) {
        this.generation = generation;
        this.diagrams = diagrams;
    }

    /**
     * @param onDone after a run that was not stopped (the auto-commit); its line
     *               goes into the task log
     */
    public GenerationTask start(String key, String provider, String prompt, NewTopicDirs dirs,
                                Supplier<String> onDone) {
        return generation.startJob(key, provider, AiTask.GENERATE_TOPIC, steps -> run(prompt, dirs, steps), onDone);
    }

    String run(String prompt, NewTopicDirs dirs, GenerationService.Steps steps) throws IOException {
        boolean ok = steps.ai(prompt);
        stopIfCancelled(dirs, steps);
        if (!ok) {
            throw new IllegalStateException("The AI run failed.");
        }
        // Empty when another topic run makes the new folders ambiguous: then none is checked.
        Set<String> added = new TreeSet<>(dirs.added().orElse(Set.of()));
        if (added.isEmpty()) {
            return "Topic run finished.";
        }
        List<Path> folders = added.stream().map(dirs.topicsDir()::resolve).toList();
        String checked = diagrams.run(folders, steps, () -> true);
        stopIfCancelled(dirs, steps);
        return "Topic written: " + String.join(", ", added) + ". " + checked;
    }

    private static void stopIfCancelled(NewTopicDirs dirs, GenerationService.Steps steps) {
        if (steps.cancelled()) {
            dirs.deleteAdded();
            throw new IllegalStateException(GenerationTask.STOPPED);
        }
    }
}
