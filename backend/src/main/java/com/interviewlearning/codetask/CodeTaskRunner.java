package com.interviewlearning.codetask;

import com.fasterxml.jackson.databind.JsonNode;
import com.interviewlearning.challenge.ChallengeDtos.TestResult;
import com.interviewlearning.codetask.CodeTaskDtos.TaskRunResult;
import com.interviewlearning.runner.JavaCodeRunner;
import com.interviewlearning.runner.RunResult;
import com.interviewlearning.topics.TopicDtos.ProjectFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Runs a learner's Solution against a task's hidden harness and decides the
 * verdict. The app and {@code CodeTaskContractTest} both go through here, so
 * what the test proves about a reference solution holds in the app.
 */
@Component
public class CodeTaskRunner {

    private static final String MAIN_CLASS = "Main";

    /**
     * A task starts Spring MVC, Jackson and H2 in a fresh JVM: about 1.5 s
     * and well under 128 MB when measured, against a snippet's few hundred ms.
     * The limits leave room for a busy machine.
     */
    public static final int DEFAULT_TIMEOUT_SECONDS = 15;
    public static final String DEFAULT_MAX_HEAP = "256m";

    private final JavaCodeRunner runner;
    private final int timeoutSeconds;
    private final String maxHeap;

    @Autowired
    public CodeTaskRunner(JavaCodeRunner runner,
                          @Value("${app.code-tasks.timeout-seconds:" + DEFAULT_TIMEOUT_SECONDS + "}") int timeoutSeconds,
                          @Value("${app.code-tasks.max-heap:" + DEFAULT_MAX_HEAP + "}") String maxHeap) {
        this.runner = runner;
        this.timeoutSeconds = timeoutSeconds;
        this.maxHeap = maxHeap;
    }

    /** With the default limits, as the app runs tasks; for tests. */
    public CodeTaskRunner(JavaCodeRunner runner) {
        this(runner, DEFAULT_TIMEOUT_SECONDS, DEFAULT_MAX_HEAP);
    }

    public TaskRunResult run(List<ProjectFile> harness, String code) {
        List<ProjectFile> files = new ArrayList<>();
        files.add(new ProjectFile(CodeTaskRepository.SOLUTION_FILE, code == null ? "" : code));
        files.addAll(harness);
        return interpret(runner.runProject(files, MAIN_CLASS, timeoutSeconds, maxHeap));
    }

    /**
     * Solved takes more than "every reported case is green": a run that stopped
     * early (System.exit in the learner's code, a killed JVM) reports only the
     * cases before it, so it must also have reached TEST_END with nothing left
     * unreported.
     */
    static TaskRunResult interpret(RunResult run) {
        List<String> planned = new ArrayList<>();
        List<TestResult> tests = new ArrayList<>();
        boolean ended = false;
        for (JsonNode ev : run.traceEvents()) {
            JsonNode state = ev.path("state");
            switch (ev.path("event").asText()) {
                case "TEST_PLAN" -> state.path("names").forEach(n -> planned.add(n.asText()));
                case "TEST" -> tests.add(new TestResult(
                        state.path("name").asText(""),
                        state.path("passed").asBoolean(false),
                        state.path("expected").asText(""),
                        state.path("actual").asText("")));
                case "TEST_END" -> ended = true;
                default -> { /* the learner's own trace events are not results */ }
            }
        }
        Set<String> reported = new HashSet<>();
        tests.forEach(t -> reported.add(t.name()));
        List<String> notRun = planned.stream().filter(n -> !reported.contains(n)).toList();

        boolean solved = run.error() == null && ended && !tests.isEmpty() && notRun.isEmpty()
                && tests.stream().allMatch(TestResult::passed);
        return new TaskRunResult(tests, notRun, run.error(), withoutBlankLines(run.output()), solved);
    }

    /** TestKit starts each report on a fresh line, which leaves blanks in the learner's output. */
    private static String withoutBlankLines(String output) {
        return output == null ? "" : String.join("\n", output.lines().filter(l -> !l.isBlank()).toList());
    }
}
