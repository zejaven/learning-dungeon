package com.interviewlearning.me;

import com.interviewlearning.ai.AiCliService;
import com.interviewlearning.me.FitCases.Case;
import com.interviewlearning.me.FitCases.Problem;
import com.interviewlearning.me.ProfileSnapshot.Section;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The code of the candidate's work tasks, read by the company-fit discussion: the repository lines
 * of work-tasks.md, the snapshot taken out of git at the task's commit, and what the prompt says.
 */
class TaskCodeTest {

    @TempDir
    Path repo;

    private String git(String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("git"));
        cmd.addAll(List.of(args));
        Process p = new ProcessBuilder(cmd).directory(repo.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(30, TimeUnit.SECONDS));
        assertEquals(0, p.exitValue(), out);
        return out.trim();
    }

    private static Section task(String ref, String text) {
        return new Section(ref, "work-tasks.md", "PB-524 — Verification migration", text);
    }

    @Test
    void onlyAWorkTasksExactRepositoryLinesCount() {
        String hash = "da1ea2005792fc70f1cc2235d508fab68eaaa346";
        Section w = task("W1", "Text.\n\n**Код задачи (репозиторий @ последний коммит задачи):**\n"
                + "- `C:\\cache\\db-scripts` @ " + hash + "\n"
                + "- `C:\\cache\\short` @ da1ea20\n");
        assertEquals(List.of(new TaskCode.Repo(Path.of("C:\\cache\\db-scripts"), hash)), TaskCode.of(w));
        assertTrue(TaskCode.of(new Section("P1", "candidate-profile.md", "x", "- `C:\\x` @ " + hash)).isEmpty());
    }

    @Test
    void theSnapshotIsTheTasksCommitWithoutSecretsAndIsGoneAfterTheRun() throws Exception {
        git("init", "-q");
        git("config", "user.email", "test@example.com");
        git("config", "user.name", "Test");
        Files.writeString(repo.resolve("Validator.java"), "class Validator { /* downgrade */ }");
        Files.writeString(repo.resolve("PasswordEncoder.java"), "class PasswordEncoder {}");
        Files.writeString(repo.resolve(".env"), "TOKEN=abc");
        Files.createDirectories(repo.resolve("config"));
        Files.writeString(repo.resolve("config/secrets.yml"), "key: abc");
        git("add", "-A");
        git("commit", "-q", "-m", "PB-524 validator");
        String commit = git("rev-parse", "HEAD");
        Files.writeString(repo.resolve("Validator.java"), "class Validator { /* later */ }");
        git("commit", "-q", "-am", "later work");

        Section w = task("W2", "- `" + repo + "` @ " + commit + "\n");
        Section missing = task("W3", "- `" + repo.resolve("gone") + "` @ " + commit + "\n");
        Path root;
        try (TaskCode.Snapshot snapshot = TaskCode.take(List.of(missing, w), TaskCode.MAX_REPOS)) {
            assertEquals(Set.of(w), snapshot.dirs().keySet(), "a repository git cannot read is skipped");
            Path dir = snapshot.dirs().get(w).get(0);
            root = snapshot.readable();
            assertTrue(dir.startsWith(root));
            assertEquals("class Validator { /* downgrade */ }", Files.readString(dir.resolve("Validator.java")));
            assertTrue(Files.exists(dir.resolve("PasswordEncoder.java")), "a class named for passwords is code");
            assertFalse(Files.exists(dir.resolve(".env")));
            assertFalse(Files.exists(dir.resolve("config/secrets.yml")));
        }
        assertFalse(Files.exists(root));
    }

    @Test
    void noCodeMeansNoFolderAndNoBlock() {
        try (TaskCode.Snapshot snapshot = TaskCode.take(List.of(task("W1", "no repositories")), 3)) {
            assertTrue(snapshot.isEmpty());
            assertNull(snapshot.readable());
        }
        assertTrue(AiCliService.claudeReadAccess(null).isEmpty());
    }

    @Test
    void theTasksOfTheThreadGetTheirCodeFirst() {
        Section p = new Section("P1", "candidate-profile.md", "Summary", "x");
        Section w1 = task("W1", "a");
        Section w2 = task("W2", "b");
        Section w3 = task("W3", "c");
        assertEquals(List.of(w3, w1, w2), FitService.codeOrder(List.of(p, w1, w2, w3), List.of("A1", "W3")));
    }

    @Test
    void claudeMayOnlyReadTheFolder() {
        List<String> flags = AiCliService.claudeReadAccess(Path.of("C:\\tmp\\code"));
        assertEquals(List.of("--add-dir", "C:\\tmp\\code", "--allowedTools", "Read,Glob,Grep"), flags.subList(0, 4));
        assertTrue(flags.get(5).contains("Bash") && flags.get(5).contains("Edit") && flags.get(5).contains("WebFetch"));
    }

    @Test
    void thePromptSaysWhereTheCodeIsAndWhatItCannotSettle() {
        Case fitCase = new Case();
        fitCase.company = "Auror";
        fitCase.role = "Engineer";
        fitCase.research = "research";
        Problem problem = new Problem();
        problem.id = "p1";
        problem.title = "Turn partner signals into usable events";
        fitCase.problems = List.of(problem);
        Section w = task("W4", "text");

        String prompt = FitPrompts.discussion(fitCase, problem, List.of(w), List.of(w), "ru", false,
                Map.of(w, List.of(Path.of("C:\\tmp\\W4-db-scripts"))));
        assertTrue(prompt.contains("- W4 (PB-524 — Verification migration): C:\\tmp\\W4-db-scripts"), prompt);
        assertTrue(prompt.contains("not who wrote which part"), prompt);
        assertFalse(FitPrompts.discussion(fitCase, problem, List.of(w), List.of(w), "ru", false)
                .contains("SOURCE CODE"));
    }

    @Test
    void theAnswerIsFoundAfterWhatTheRunSaidBetweenItsToolCalls() {
        String reply = "Let me check the validator { it is in db-scripts }.\n"
                + "Found it: {\"status\": \"x\"} is not the answer.\n"
                + "{\"reply\": \"В коде такие записи получают статус X.\", \"status\": \"OPEN\", \"story\": \"\", "
                + "\"refs\": [\"W4\"], \"need\": []}\nDone.";
        FitPrompts.Reply parsed = FitPrompts.parseReply(reply, Set.of("W4"));
        assertTrue(parsed.readable());
        assertEquals("В коде такие записи получают статус X.", parsed.reply());
        assertEquals(List.of("W4"), parsed.refs());
    }

    @Test
    void filesThatUsuallyHoldSecretsAreKnownByName() {
        assertTrue(TaskCode.secret(".env.local"));
        assertTrue(TaskCode.secret("db-credentials.properties"));
        assertTrue(TaskCode.secret("server.pem"));
        assertFalse(TaskCode.secret("CredentialService.java"));
    }
}
