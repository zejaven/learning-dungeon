package com.interviewlearning.generation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.config.RepoPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Parses the Mermaid diagrams of topic files with Mermaid itself, through
 * {@code frontend/scripts/check-mermaid.mjs}: the same {@code mermaid.parse} the
 * app calls before drawing a diagram. A diagram that fails it is shown to the
 * learner as raw source, silently, so nothing but this check notices.
 *
 * <p>It needs Node on PATH and {@code frontend/node_modules}. Without them the
 * check says it did not run instead of failing: a generation is not refused
 * because a diagram could not be checked.
 */
@Component
public class MermaidCheck {

    private static final Logger log = LoggerFactory.getLogger(MermaidCheck.class);
    private static final long TIMEOUT_SECONDS = 120;

    /** One diagram that does not parse. {@code where} is a line or a JSON path inside {@code file}. */
    public record Problem(String file, String where, String error, String source) {
    }

    /**
     * @param ran      false when the check could not run; then {@code problems} is
     *                 empty and {@code why} says why
     */
    public record Result(boolean ran, List<Problem> problems, String why) {
        static Result notRun(String why) {
            return new Result(false, List.of(), why);
        }

        public boolean broken() {
            return !problems.isEmpty();
        }
    }

    private final RepoPaths repoPaths;
    private final ObjectMapper mapper;

    public MermaidCheck(RepoPaths repoPaths, ObjectMapper mapper) {
        this.repoPaths = repoPaths;
        this.mapper = mapper;
    }

    private Path frontendDir() {
        return repoPaths.repoRoot().resolve("frontend");
    }

    private Path script() {
        return frontendDir().resolve("scripts").resolve("check-mermaid.mjs");
    }

    /** Why the check cannot run here, or null when it can. */
    public String unavailable() {
        if (!Files.isRegularFile(script())) {
            return "no " + script();
        }
        if (!Files.isDirectory(frontendDir().resolve("node_modules").resolve("mermaid"))) {
            return "frontend/node_modules has no mermaid (run npm install in frontend/)";
        }
        return null;
    }

    /** Checks the given files and folders (folders recursively: *.md and *.json). */
    public Result check(List<Path> paths) {
        List<Path> existing = paths.stream().filter(Files::exists).toList();
        if (existing.isEmpty()) {
            return new Result(true, List.of(), null);
        }
        String why = unavailable();
        if (why != null) {
            return Result.notRun(why);
        }
        List<String> cmd = new ArrayList<>(List.of("node", script().toString(), "--json"));
        existing.forEach(p -> cmd.add(p.toAbsolutePath().toString()));
        Path out = null;
        try {
            out = Files.createTempFile("mermaid-check", ".json");
            Process process = new ProcessBuilder(cmd)
                    .directory(frontendDir().toFile())
                    .redirectErrorStream(false)
                    .redirectOutput(out.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            process.getOutputStream().close();
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                return Result.notRun("the check did not finish in " + TIMEOUT_SECONDS + " s");
            }
            int exit = process.exitValue();
            String json = Files.readString(out, StandardCharsets.UTF_8).strip();
            if ((exit != 0 && exit != 1) || !json.startsWith("[")) {
                return Result.notRun("the check failed (exit " + exit + ")");
            }
            List<Problem> problems = mapper.readValue(json, new TypeReference<List<Problem>>() { });
            return new Result(true, problems.stream()
                    .map(p -> new Problem(frontendDir().resolve(p.file()).normalize().toString(),
                            p.where(), p.error(), p.source()))
                    .toList(), null);
        } catch (IOException e) {
            // Typically: node is not on PATH.
            return Result.notRun("could not run node: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.notRun("interrupted");
        } finally {
            if (out != null) {
                try {
                    Files.deleteIfExists(out);
                } catch (IOException e) {
                    log.debug("Could not delete {}: {}", out, e.getMessage());
                }
            }
        }
    }
}
