package com.interviewlearning.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Resolves filesystem locations the backend needs, all relative to the
 * repository root. Kept in one place so dev (bootRun) and packaged runs behave
 * the same.
 */
@Component
public class RepoPaths {

    private static final Logger log = LoggerFactory.getLogger(RepoPaths.class);

    private final Path repoRoot;

    public RepoPaths(@Value("${app.repo-root:}") String configuredRoot) {
        Path root;
        if (configuredRoot != null && !configuredRoot.isBlank()) {
            root = Path.of(configuredRoot);
        } else {
            root = findRepoRoot(Path.of(System.getProperty("user.dir")));
        }
        this.repoRoot = root.toAbsolutePath().normalize();
    }

    /**
     * Walks up from {@code start} until it finds a directory containing {@code .git}
     * or {@code topics/}, which identifies the repository root regardless of which
     * subdirectory the JVM was launched from (e.g. {@code backend/} vs repo root).
     */
    private static Path findRepoRoot(Path start) {
        Path p = start.toAbsolutePath();
        while (p != null) {
            if (Files.isDirectory(p.resolve(".git")) || Files.isDirectory(p.resolve("topics"))) {
                return p;
            }
            p = p.getParent();
        }
        return start;
    }

    @PostConstruct
    void logResolved() {
        log.info("Repo root: {}", repoRoot);
        log.info("Topics dir: {}", topicsDir());
        log.info("visual-runtime jar: {}",
                visualRuntimeJar().map(Path::toString).orElse("<not built yet>"));
        log.info("Task libraries: {}", taskLibJars().isEmpty() ? "<not built yet>" : taskLibJars().size() + " jars");
    }

    public Path repoRoot() {
        return repoRoot;
    }

    /** The public topic root, committed to Git. New topics of every public domain are created here. */
    public Path topicsDir() {
        return repoRoot.resolve("topics");
    }

    /**
     * The private topic root, ignored by Git: topics built from the user's own
     * profile (the {@code me} domain) live here so they never reach the public
     * repository. It sits inside the repo because every AI CLI runs with the repo
     * root as its working directory.
     */
    public Path privateTopicsDir() {
        return repoRoot.resolve("topics-private");
    }

    /** Both topic roots, the public one first: it wins when an id exists in both. */
    public List<Path> topicRoots() {
        return List.of(topicsDir(), privateTopicsDir());
    }

    /**
     * The folder of topic {@code id} in whichever root holds it. An id found in
     * neither resolves into the public root, so a read of it fails as a missing
     * topic always did. Callers validate {@code id}; this only picks the root.
     */
    public Path topicDir(String id) {
        for (Path root : topicRoots()) {
            Path dir = root.resolve(id);
            if (Files.isDirectory(dir)) {
                return dir;
            }
        }
        return topicsDir().resolve(id);
    }

    /** True for a path inside the private topic root: nothing there may be committed. */
    public boolean isPrivate(Path path) {
        return path.toAbsolutePath().normalize().startsWith(privateTopicsDir());
    }

    public Path promptsDir() {
        return repoRoot.resolve("prompts");
    }

    /** Locates the most recent visual-runtime*.jar under visual-runtime/build/libs. */
    public Optional<Path> visualRuntimeJar() {
        Path libs = repoRoot.resolve("visual-runtime").resolve("build").resolve("libs");
        if (!Files.isDirectory(libs)) {
            return Optional.empty();
        }
        try (var stream = Files.list(libs)) {
            return stream
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        return n.startsWith("visual-runtime") && n.endsWith(".jar");
                    })
                    .max(Comparator.comparingLong(p -> p.toFile().lastModified()));
        } catch (IOException e) {
            log.warn("Failed to list {}: {}", libs, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * The jars code tasks may use (Spring MVC, spring-test, Jackson, Bean
     * Validation, Spring Data JPA, Spring JDBC, H2, taskkit), copied into task-libs/build/libs by
     * {@code :task-libs:syncTaskLibs}. Empty until that has run.
     */
    /** Lombok among the task libraries: the annotation processor for sources that import it. */
    public java.util.Optional<Path> lombokJar() {
        return taskLibJars().stream()
                .filter(p -> p.getFileName().toString().startsWith("lombok-"))
                .findFirst();
    }

    public List<Path> taskLibJars() {
        Path libs = repoRoot.resolve("task-libs").resolve("build").resolve("libs");
        if (!Files.isDirectory(libs)) {
            return List.of();
        }
        try (var stream = Files.list(libs)) {
            return stream.filter(p -> p.getFileName().toString().endsWith(".jar")).sorted().toList();
        } catch (IOException e) {
            log.warn("Failed to list {}: {}", libs, e.getMessage());
            return List.of();
        }
    }
}
