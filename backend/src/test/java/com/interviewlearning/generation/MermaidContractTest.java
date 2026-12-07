package com.interviewlearning.generation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.config.RepoPaths;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every Mermaid diagram under {@code topics/} must parse with Mermaid itself: a
 * broken one is shown as raw source, and nothing else would notice. Needs Node
 * and {@code frontend/node_modules}; skipped without them, like the code-task
 * contract test without the task libraries.
 */
class MermaidContractTest {

    private final RepoPaths repoPaths = new RepoPaths("");
    private final MermaidCheck check = new MermaidCheck(repoPaths, new ObjectMapper());

    private MermaidCheck.Result run(List<Path> paths) {
        MermaidCheck.Result result = check.check(paths);
        Assumptions.assumeTrue(result.ran(), () -> "Mermaid check unavailable: " + result.why());
        return result;
    }

    @Test
    void everyDiagramOfEveryTopicParses() {
        MermaidCheck.Result result = run(List.of(repoPaths.topicsDir()));
        assertTrue(result.problems().isEmpty(), () -> result.problems().size() + " diagram(s) do not parse "
                + "(cd frontend && node scripts/check-mermaid.mjs):\n" + result.problems().stream()
                .map(p -> p.file() + " " + p.where() + ": " + p.error().lines().findFirst().orElse(""))
                .collect(Collectors.joining("\n")));
    }

    /** A check nobody has seen fail proves nothing: these are the shapes found broken in topics. */
    @Test
    void theCheckCatchesBrokenDiagramsInMarkdownAndLessons(@TempDir Path dir) throws IOException {
        Path md = dir.resolve("explanation.en.md");
        Files.writeString(md, """
                # T

                ```mermaid
                sequenceDiagram
                  participant A
                  participant B
                  B->>B: UPDATE balance = 200; COMMIT
                ```

                ```mermaid
                sequenceDiagram
                  participant A
                  A->>B: fine, COMMIT
                ```
                """);
        Path json = dir.resolve("learning-atoms.json");
        Files.writeString(json, """
                {"atoms": [{"id": "a", "discovery": [{"id": "d",
                  "reveal": {"en": "x\\n\\n```mermaid\\nerDiagram\\n  T {\\n    bigint id FK_UK\\n  }\\n```\\n"},
                  "mermaid": {"en": "flowchart LR\\n  A --> B"}}]}]}
                """);
        MermaidCheck.Result result = run(List.of(dir));
        assertEquals(2, result.problems().size(), () -> result.problems().toString());
        assertTrue(result.problems().stream().anyMatch(p -> p.file().endsWith("explanation.en.md")
                && p.where().equals("line 3") && p.source().contains("200; COMMIT")), result.problems()::toString);
        assertTrue(result.problems().stream().anyMatch(p -> p.file().endsWith("learning-atoms.json")
                && p.where().startsWith("atoms[0].discovery[0].reveal.en")), result.problems()::toString);
    }
}
