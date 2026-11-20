package com.interviewlearning.runner;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.topics.TopicDtos.ProjectFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Compiles a single-file Java snippet (in process, using the JDK compiler API)
 * and runs the resulting class in a <em>separate</em> JVM with a heap cap and a
 * wall-clock timeout. The child JVM has the visual-runtime jar on its classpath
 * so user code can drive the learning models that emit {@code @@TRACE@@} events,
 * plus the task libraries ({@code task-libs/}: Spring MVC with spring-test,
 * Jackson, Bean Validation, Spring JDBC, H2) so code tasks use the real stack.
 */
@Service
public class JavaCodeRunner {

    private static final Logger log = LoggerFactory.getLogger(JavaCodeRunner.class);

    private static final Pattern PUBLIC_CLASS = Pattern.compile("public\\s+(?:final\\s+)?class\\s+(\\w+)");
    private static final Pattern ANY_CLASS = Pattern.compile("\\bclass\\s+(\\w+)");

    /** Cap on captured output lines — protects the backend heap from a runaway println loop. */
    private static final int MAX_OUTPUT_LINES = 10_000;

    /**
     * java.util.logging setup for the child JVM. Spring, Hibernate Validator and
     * the task libraries log through JUL, and at its default INFO level every run
     * would print "Initializing Servlet" lines, and every deliberate 400 a WARNING,
     * into the output the learner reads. Their own code's logging stays at WARNING.
     */
    private static final String LOGGING_CONFIG = "sandbox-logging.properties";
    private static final String LOGGING_PROPERTIES = """
            handlers=java.util.logging.ConsoleHandler
            .level=WARNING
            org.springframework.level=SEVERE
            org.hibernate.validator.level=SEVERE
            """;

    private final RepoPaths repoPaths;
    private final ObjectMapper mapper;
    private final int timeoutSeconds;
    private final String maxHeap;

    public JavaCodeRunner(RepoPaths repoPaths,
                          ObjectMapper mapper,
                          @Value("${app.runner.timeout-seconds:5}") int timeoutSeconds,
                          @Value("${app.runner.max-heap:128m}") String maxHeap) {
        this.repoPaths = repoPaths;
        this.mapper = mapper;
        this.timeoutSeconds = timeoutSeconds;
        this.maxHeap = maxHeap;
    }

    public RunResult run(String code) {
        if (code == null || code.isBlank()) {
            return RunResult.failure("No code provided.");
        }
        String className = detectClassName(code);
        Path workDir;
        try {
            workDir = Files.createTempDirectory("ilrun-");
        } catch (IOException e) {
            return RunResult.failure("Could not create temp dir: " + e.getMessage());
        }

        try {
            Path src = workDir.resolve(className + ".java");
            Files.writeString(src, code, StandardCharsets.UTF_8);

            String classpath = buildClasspath(workDir);

            String compileError = compile(src, workDir, classpath);
            if (compileError != null) {
                return new RunResult(false, "", List.of(), compileError);
            }
            return execute(className, workDir, classpath);
        } catch (IOException e) {
            return RunResult.failure("Runner I/O error: " + e.getMessage());
        } finally {
            deleteRecursively(workDir);
        }
    }

    /**
     * Compiles a multi-file project and runs {@code mainClass} in the sandboxed
     * child JVM (same heap/timeout limits as {@link #run}). Used by challenge
     * topics: the user's Solution plus a hidden test harness, where the harness's
     * {@code main} drives the test cases and emits {@code @@TRACE@@} TEST events.
     */
    public RunResult runProject(List<ProjectFile> files, String mainClass) {
        return runProject(files, mainClass, timeoutSeconds, maxHeap);
    }

    /**
     * Same, with its own limits: code tasks start Spring MVC, Jackson and H2,
     * which need more time and heap than a snippet.
     */
    public RunResult runProject(List<ProjectFile> files, String mainClass, int timeoutSeconds, String maxHeap) {
        if (files == null || files.isEmpty()) {
            return RunResult.failure("No files to run.");
        }
        Path workDir;
        try {
            workDir = Files.createTempDirectory("ilproj-");
        } catch (IOException e) {
            return RunResult.failure("Could not create temp dir: " + e.getMessage());
        }
        try {
            List<Path> srcs = new ArrayList<>();
            for (ProjectFile f : files) {
                if (f.path() == null || !f.path().endsWith(".java")) {
                    continue;
                }
                Path dest = workDir.resolve(f.path()).normalize();
                if (!dest.startsWith(workDir)) {
                    continue;
                }
                Path parent = dest.getParent();
                Files.createDirectories(parent == null ? workDir : parent);
                Files.writeString(dest, f.content() == null ? "" : f.content(), StandardCharsets.UTF_8);
                srcs.add(dest);
            }
            if (srcs.isEmpty()) {
                return RunResult.failure("No .java files to run.");
            }
            String classpath = buildClasspath(workDir);
            String compileError = compileSources(srcs, workDir, classpath);
            if (compileError != null) {
                return new RunResult(false, "", List.of(), compileError);
            }
            return execute(mainClass, workDir, classpath, timeoutSeconds, maxHeap);
        } catch (IOException e) {
            return RunResult.failure("Runner I/O error: " + e.getMessage());
        } finally {
            deleteRecursively(workDir);
        }
    }

    private String detectClassName(String code) {
        Matcher m = PUBLIC_CLASS.matcher(code);
        if (m.find()) {
            return m.group(1);
        }
        Matcher any = ANY_CLASS.matcher(code);
        if (any.find()) {
            return any.group(1);
        }
        return "Playground";
    }

    private String buildClasspath(Path workDir) {
        List<String> entries = new ArrayList<>();
        entries.add(workDir.toString());
        repoPaths.visualRuntimeJar().ifPresent(p -> entries.add(p.toString()));
        repoPaths.taskLibJars().forEach(p -> entries.add(p.toString()));
        return String.join(File.pathSeparator, entries);
    }

    /** @return null on success, or the collected compiler diagnostics. */
    private String compile(Path src, Path outDir, String classpath) {
        return compileSources(List.of(src), outDir, classpath);
    }

    /**
     * Compiles a multi-file project for validity only — no execution. Used by the
     * structural (design-pattern) topics, where we just need to know the sources
     * are valid before parsing them into a class graph.
     *
     * @return null on success, or the collected compiler diagnostics
     */
    public String compileFiles(List<ProjectFile> files) {
        if (files == null || files.isEmpty()) {
            return "No files to compile.";
        }
        Path workDir;
        try {
            workDir = Files.createTempDirectory("ilcompile-");
        } catch (IOException e) {
            return "Could not create temp dir: " + e.getMessage();
        }
        try {
            List<Path> srcs = new ArrayList<>();
            for (ProjectFile f : files) {
                if (f.path() == null || !f.path().endsWith(".java")) {
                    continue;
                }
                Path dest = workDir.resolve(f.path()).normalize();
                if (!dest.startsWith(workDir)) {
                    continue; // guard against path traversal in the supplied path
                }
                Path parent = dest.getParent();
                Files.createDirectories(parent == null ? workDir : parent);
                Files.writeString(dest, f.content() == null ? "" : f.content(), StandardCharsets.UTF_8);
                srcs.add(dest);
            }
            if (srcs.isEmpty()) {
                return "No .java files to compile.";
            }
            return compileSources(srcs, workDir, buildClasspath(workDir));
        } catch (IOException e) {
            return "Compile I/O error: " + e.getMessage();
        } finally {
            deleteRecursively(workDir);
        }
    }

    private static boolean usesLombok(List<Path> srcs) {
        for (Path src : srcs) {
            try {
                if (Files.readString(src, StandardCharsets.UTF_8).contains("lombok.")) {
                    return true;
                }
            } catch (IOException e) {
                // unreadable here means javac reports it; no reason to run Lombok
            }
        }
        return false;
    }

    private String compileSources(List<Path> srcs, Path outDir, String classpath) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            return "No system Java compiler available — backend must run on a JDK.";
        }
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm =
                     compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            Iterable<? extends JavaFileObject> units =
                    fm.getJavaFileObjectsFromFiles(srcs.stream().map(Path::toFile).toList());
            // -parameters, as Spring Boot's build sets it: without it Spring MVC
            // cannot name an unannotated @PathVariable/@RequestParam and fails
            // the request.
            List<String> options = new ArrayList<>(List.of(
                    "-classpath", classpath,
                    "-d", outDir.toString(),
                    "-parameters"));
            // Annotation processing stays off except for Lombok, and only when a
            // source uses it: the processor costs compile time and nothing else
            // on the classpath has any business running inside this JVM.
            Optional<Path> lombok = usesLombok(srcs) ? repoPaths.lombokJar() : Optional.empty();
            if (lombok.isPresent()) {
                options.addAll(List.of("-processorpath", lombok.get().toString()));
            } else {
                options.add("-proc:none");
            }
            // javac runs in-process; give it a wall-clock budget so pathological
            // sources cannot pin an HTTP thread. The pool thread is a daemon, so a
            // stuck compile cannot block JVM shutdown either.
            ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "javac");
                t.setDaemon(true);
                return t;
            });
            boolean ok;
            long compileTimeout = timeoutSeconds * 3L;
            try {
                ok = pool.submit(compiler.getTask(null, fm, diagnostics, options, null, units)::call)
                        .get(compileTimeout, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                return "Compilation timed out after " + compileTimeout + "s.";
            } catch (ExecutionException e) {
                return "Compiler error: " + e.getCause();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "Compilation interrupted.";
            } finally {
                pool.shutdownNow();
            }
            if (ok) {
                return null;
            }
            StringBuilder sb = new StringBuilder("Compilation failed:\n");
            for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                sb.append(d.getKind()).append(": ");
                if (d.getSource() != null) {
                    sb.append(new File(d.getSource().getName()).getName()).append(' ');
                }
                if (d.getLineNumber() >= 0) {
                    sb.append("line ").append(d.getLineNumber()).append(": ");
                }
                sb.append(d.getMessage(null)).append('\n');
            }
            return sb.toString();
        } catch (IOException e) {
            return "Compiler error: " + e.getMessage();
        }
    }

    private RunResult execute(String className, Path workDir, String classpath) {
        return execute(className, workDir, classpath, timeoutSeconds, maxHeap);
    }

    private RunResult execute(String className, Path workDir, String classpath, int timeoutSeconds, String maxHeap) {
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Path loggingConfig = workDir.resolve(LOGGING_CONFIG);
        try {
            Files.writeString(loggingConfig, LOGGING_PROPERTIES, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return RunResult.failure("Runner I/O error: " + e.getMessage());
        }
        List<String> command = List.of(
                javaBin,
                "-Xmx" + maxHeap,
                "-XX:+UseSerialGC",
                "-Dfile.encoding=UTF-8",
                "-Dstdout.encoding=UTF-8",
                "-Dstderr.encoding=UTF-8",
                "-Djava.util.logging.config.file=" + loggingConfig,
                "-classpath", classpath,
                className
        );

        ProcessBuilder pb = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectErrorStream(true);

        TraceCollector collector = new TraceCollector(mapper);
        Process process = null;
        try {
            process = pb.start();

            // Drain output on a separate thread so the child never blocks on a
            // full pipe while we wait for the timeout. The buffer is capped so a
            // runaway println loop cannot exhaust the backend heap.
            Process child = process;
            List<String> lines = Collections.synchronizedList(new ArrayList<>());
            AtomicBoolean truncated = new AtomicBoolean(false);
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (lines.size() < MAX_OUTPUT_LINES) {
                            lines.add(line);
                        } else {
                            truncated.set(true);
                        }
                    }
                } catch (IOException ignored) {
                    // process ended / stream closed
                }
            });
            reader.setDaemon(true);
            reader.start();

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                reader.join(1000);
                drain(lines, truncated, collector);
                return new RunResult(false, collector.output(), collector.events(),
                        "Execution timed out after " + timeoutSeconds + "s (possible infinite loop).");
            }

            reader.join(2000);
            drain(lines, truncated, collector);

            int exit = process.exitValue();
            if (exit != 0) {
                return new RunResult(false, collector.output(), collector.events(),
                        "Program exited with code " + exit + ".");
            }
            return new RunResult(true, collector.output(), collector.events(), null);
        } catch (IOException e) {
            return RunResult.failure("Failed to start JVM: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return RunResult.failure("Run interrupted.");
        }
    }

    /** Feeds the captured lines to the collector, appending a marker if output was truncated. */
    private static void drain(List<String> lines, AtomicBoolean truncated, TraceCollector collector) {
        List<String> snapshot;
        synchronized (lines) {
            snapshot = new ArrayList<>(lines);
        }
        if (truncated.get()) {
            snapshot.add("[output truncated after " + MAX_OUTPUT_LINES + " lines]");
        }
        snapshot.forEach(collector::accept);
    }

    private void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    log.debug("Could not delete {}: {}", p, e.getMessage());
                }
            });
        } catch (IOException e) {
            log.debug("Cleanup failed for {}: {}", dir, e.getMessage());
        }
    }
}
