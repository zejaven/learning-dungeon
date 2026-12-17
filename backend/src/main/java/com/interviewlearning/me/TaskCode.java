package com.interviewlearning.me;

import com.interviewlearning.me.ProfileSnapshot.Section;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The code of the candidate's work tasks, for the company-fit discussion to read instead of asking
 * the candidate how their own system worked.
 *
 * <p>{@code work-tasks.md} lists, under a task, each repository it touched with the task's last
 * commit there — {@code - `<path>` @ <full hash>}, written by the vault export from the Job Search
 * App's work history. That path is often not a working tree (the app unpacks only the history of
 * an archived repository), and a working tree would be on another branch anyway, so the code is
 * taken out of the history as that commit left it ({@code git archive}), into a temporary folder the
 * AI may read, which is deleted after the run. The same approach as the Job Search App's own
 * description agent.
 *
 * <p>Files that usually hold credentials are left out of the snapshot: the code goes to the model.
 */
public final class TaskCode {

    private static final Logger log = LoggerFactory.getLogger(TaskCode.class);

    /** Repositories one run may read: each is a repository, and the run should read, not browse. */
    public static final int MAX_REPOS = 3;
    /** A snapshot larger than this is cut off: the model needs a few files, found with Grep. */
    static final long MAX_BYTES = 400L * 1024 * 1024;
    private static final long GIT_TIMEOUT_SECONDS = 180;

    private static final Pattern REPO_LINE = Pattern.compile("(?m)^- `([^`]+)` @ ([0-9a-f]{40})\\s*$");

    /** File names that usually carry secrets; their content is never copied out. */
    private static final Pattern SECRET_NAME = Pattern.compile(
            "(?i)(^\\.env(\\..*)?$|^\\.npmrc$|^\\.pypirc$|^\\.netrc$|^id_(rsa|dsa|ecdsa|ed25519)$"
                    + "|\\.(pem|key|p12|pfx|jks|keystore|kdbx)$"
                    // a config file named for secrets; a class named for them (PasswordEncoder.java) is code
                    + "|(secret|credential|password|token)[^/]*\\.(ya?ml|properties|json|env|txt|conf|ini|xml|toml)$)");

    private TaskCode() {
    }

    /** A repository of a task, at the task's last commit in it. */
    public record Repo(Path path, String commit) {

        /** The folder name of the snapshot: the repository's own name. */
        String name() {
            Path file = path.getFileName();
            String name = file == null ? "repo" : file.toString();
            return name.replaceAll("[^A-Za-z0-9._-]+", "-");
        }
    }

    /** The repositories a work-task section names; none for any other section. */
    public static List<Repo> of(Section section) {
        List<Repo> repos = new ArrayList<>();
        if (!ProfileSnapshot.isWorkTask(section)) {
            return repos;
        }
        Matcher m = REPO_LINE.matcher(section.text());
        while (m.find()) {
            try {
                repos.add(new Repo(Path.of(m.group(1).strip()), m.group(2)));
            } catch (RuntimeException e) {
                log.debug("Not a path in {}: {}", section.ref(), m.group(1));
            }
        }
        return repos;
    }

    static boolean secret(String fileName) {
        return SECRET_NAME.matcher(fileName).find();
    }

    /**
     * Snapshots of the code of {@code sections}' work tasks, in their order, at most {@code max}
     * repositories (one repository at one commit once). A repository git cannot read is skipped
     * with a line in the log: the discussion goes on from the profile alone.
     */
    public static Snapshot take(List<Section> sections, int max) {
        Snapshot snapshot = new Snapshot();
        if (max <= 0) {
            return snapshot;
        }
        Set<String> seen = new HashSet<>();
        int taken = 0;
        for (Section section : sections) {
            for (Repo repo : of(section)) {
                if (taken >= max) {
                    return snapshot;
                }
                if (!seen.add(repo.path().toString().toLowerCase(Locale.ROOT) + "@" + repo.commit())) {
                    continue;
                }
                try {
                    Path dir = snapshot.root().resolve(section.ref() + "-" + repo.name());
                    extract(repo, dir);
                    snapshot.add(section, dir);
                    taken++;
                } catch (IOException | RuntimeException e) {
                    log.warn("No code snapshot of {} for {}: {}", repo.path(), section.ref(), e.getMessage());
                }
            }
        }
        return snapshot;
    }

    private static void extract(Repo repo, Path dir) throws IOException {
        if (!Files.isDirectory(repo.path())) {
            throw new IOException("the repository folder is not there");
        }
        Files.createDirectories(dir);
        Path zip = Files.createTempFile(dir.getParent(), "archive-", ".zip");
        try {
            // safe.directory: a repository on another drive or owned by another account (Google Drive,
            // an unpacked archive) is otherwise refused as "dubious ownership"
            Process process = new ProcessBuilder("git", "-c", "safe.directory=*", "-C", repo.path().toString(),
                    "archive", "--format=zip", "-o", zip.toString(), repo.commit())
                    .redirectErrorStream(true).start();
            String output;
            try (InputStream in = process.getInputStream()) {
                output = new String(in.readAllBytes());
            }
            if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("git archive timed out");
            }
            if (process.exitValue() != 0) {
                throw new IOException("git archive failed: " + output.strip());
            }
            unzip(zip, dir);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } finally {
            Files.deleteIfExists(zip);
        }
    }

    private static void unzip(Path zip, Path dir) throws IOException {
        Path root = dir.toAbsolutePath().normalize();
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                Path target = root.resolve(entry.getName()).normalize();
                if (!target.startsWith(root)) {
                    continue; // zip slip
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                if (secret(target.getFileName().toString())) {
                    continue;
                }
                if (total > MAX_BYTES) {
                    log.warn("Code snapshot {} cut at {} MB", dir.getFileName(), MAX_BYTES / 1024 / 1024);
                    return;
                }
                Files.createDirectories(target.getParent());
                total += Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /** The snapshots of one run: a temporary folder, deleted on {@link #close}. */
    public static final class Snapshot implements AutoCloseable {

        private Path root;
        private final Map<Section, List<Path>> dirs = new LinkedHashMap<>();

        private Path root() throws IOException {
            if (root == null) {
                root = Files.createTempDirectory("dungeon-task-code-");
            }
            return root;
        }

        private void add(Section section, Path dir) {
            dirs.computeIfAbsent(section, s -> new ArrayList<>()).add(dir);
        }

        /** Each work task that has code, with the folders of its repositories. */
        public Map<Section, List<Path>> dirs() {
            return dirs;
        }

        /** The folder the AI is given to read, or null when there is no code. */
        public Path readable() {
            return dirs.isEmpty() ? null : root;
        }

        public boolean isEmpty() {
            return dirs.isEmpty();
        }

        @Override
        public void close() {
            if (root == null) {
                return;
            }
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException e) {
                        log.debug("Could not delete {}: {}", p, e.getMessage());
                    }
                }
            } catch (IOException e) {
                log.warn("Could not delete the code snapshot {}: {}", root, e.getMessage());
            }
        }
    }
}
