package com.interviewlearning.runner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.topics.TopicDtos.ProjectFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaCodeRunnerProjectTest {

    private final RepoPaths repoPaths = new RepoPaths("");
    private final JavaCodeRunner runner = new JavaCodeRunner(repoPaths, new ObjectMapper(), 15, "128m");

    @Test
    void runsSolutionPlusHarnessAndReportsTestEvents() {
        Assumptions.assumeTrue(repoPaths.visualRuntimeJar().isPresent(),
                "visual-runtime jar not built — run ./gradlew :visual-runtime:jar first");

        List<ProjectFile> files = List.of(
                new ProjectFile("Solution.java",
                        "public class Solution { public int twice(int x) { return x * 2; } }"),
                new ProjectFile("Main.java",
                        "import visual.TestKit;\n"
                                + "public class Main {\n"
                                + "  public static void main(String[] a) {\n"
                                + "    Solution s = new Solution();\n"
                                + "    TestKit.expect(\"two\", 4, s.twice(2));\n"
                                + "    TestKit.expect(\"bad\", 7, s.twice(3));\n"
                                + "  }\n"
                                + "}")
        );

        RunResult r = runner.runProject(files, "Main");
        assertNull(r.error(), () -> "unexpected error: " + r.error());

        List<JsonNode> tests = r.traceEvents().stream()
                .filter(e -> "TEST".equals(e.path("event").asText()))
                .toList();
        assertEquals(2, tests.size(), "two test cases");
        assertEquals(true, tests.get(0).path("state").path("passed").asBoolean(), "twice(2) == 4 passes");
        assertEquals(false, tests.get(1).path("state").path("passed").asBoolean(), "twice(3) != 7 fails");
    }

    /**
     * Code tasks run against the real Spring MVC: an unannotated-name
     * {@code @PathVariable} needs javac's -parameters, and the framework's INFO
     * logging must not reach the output the learner reads.
     */
    @Test
    void runsAControllerThroughMockMvcQuietly() {
        Assumptions.assumeTrue(!repoPaths.taskLibJars().isEmpty(),
                "task libraries not built — run ./gradlew :task-libs:syncTaskLibs first");

        List<ProjectFile> files = List.of(
                new ProjectFile("Solution.java", """
                        import org.springframework.web.bind.annotation.*;
                        record Greeting(String text) {}
                        @RestController
                        class HelloController {
                            @GetMapping("/hello/{name}")
                            Greeting hello(@PathVariable String name) { return new Greeting("hi " + name); }
                        }
                        """),
                new ProjectFile("Main.java", """
                        import org.springframework.test.web.servlet.MockMvc;
                        import org.springframework.test.web.servlet.setup.MockMvcBuilders;
                        import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
                        public class Main {
                            public static void main(String[] a) throws Exception {
                                MockMvc mvc = MockMvcBuilders.standaloneSetup(new HelloController()).build();
                                System.out.println(mvc.perform(get("/hello/ann")).andReturn()
                                        .getResponse().getContentAsString());
                            }
                        }
                        """));

        RunResult r = runner.runProject(files, "Main", 30, "256m");
        assertNull(r.error(), () -> "unexpected error: " + r.error() + "\n" + r.output());
        assertEquals("{\"text\":\"hi ann\"}", r.output().strip(), "only the program's own output");
    }

    /** Lombok runs as the annotation processor for a source that imports it. */
    @Test
    void lombokGeneratesAccessorsAndConstructors() {
        Assumptions.assumeTrue(repoPaths.lombokJar().isPresent(),
                "Lombok not among the task libraries — run ./gradlew :task-libs:syncTaskLibs first");

        List<ProjectFile> files = List.of(
                new ProjectFile("Solution.java", """
                        import lombok.Getter;
                        import lombok.RequiredArgsConstructor;
                        import lombok.Setter;
                        @Getter @Setter
                        class User { private String name; private boolean active; }
                        @RequiredArgsConstructor
                        class Greeter {
                            private final String prefix;
                            String greet(User u) { return prefix + u.getName() + (u.isActive() ? "" : " (off)"); }
                        }
                        """),
                new ProjectFile("Main.java", """
                        public class Main {
                            public static void main(String[] a) {
                                User u = new User();
                                u.setName("ann");
                                System.out.println(new Greeter("hi ").greet(u));
                            }
                        }
                        """));

        long started = System.nanoTime();
        RunResult r = runner.runProject(files, "Main", 30, "256m");
        long millis = (System.nanoTime() - started) / 1_000_000;
        assertNull(r.error(), () -> "unexpected error: " + r.error() + "\n" + r.output());
        assertEquals("hi ann (off)", r.output().strip());
        System.out.println("Lombok compile + run: " + millis + " ms");
    }

    /**
     * taskkit.TaskApp wires entities, Spring Data repositories and services the
     * way Spring Boot would: a derived query works, a {@code @Transactional}
     * method flushes dirty entities without save() and rolls back on an exception.
     */
    @Test
    void taskAppRunsSpringDataJpaWithTransactions() {
        Assumptions.assumeTrue(repoPaths.lombokJar().isPresent()
                        && repoPaths.taskLibJars().stream().anyMatch(j -> j.getFileName().toString().startsWith("taskkit")),
                "task libraries not built — run ./gradlew :task-libs:syncTaskLibs first");

        List<ProjectFile> files = List.of(
                new ProjectFile("Solution.java", """
                        import jakarta.persistence.*;
                        import lombok.*;
                        import org.springframework.data.jpa.repository.JpaRepository;
                        import org.springframework.stereotype.Service;
                        import org.springframework.transaction.annotation.Transactional;
                        import java.util.List;
                        @Entity @Table(name = "accounts") @Getter @Setter
                        class Account {
                            @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
                            private String ownerName;
                            private long balance;
                        }
                        interface AccountRepository extends JpaRepository<Account, Long> {
                            List<Account> findByOwnerName(String ownerName);
                        }
                        @Service @RequiredArgsConstructor
                        class Transfers {
                            private final AccountRepository accounts;
                            @Transactional
                            void move(long from, long to, long amount) {
                                Account a = accounts.findById(from).orElseThrow();
                                Account b = accounts.findById(to).orElseThrow();
                                a.setBalance(a.getBalance() - amount);
                                b.setBalance(b.getBalance() + amount);
                                if (b.getBalance() > 150) throw new IllegalStateException("limit");
                            }
                        }
                        """),
                new ProjectFile("Main.java", """
                        import taskkit.TaskApp;
                        public class Main {
                            public static void main(String[] a) {
                                TaskApp app = TaskApp.start("accounts", "create table accounts ("
                                        + "id bigint auto_increment primary key, owner_name varchar(20), balance bigint)",
                                        Account.class, AccountRepository.class, Transfers.class);
                                app.jdbc().update("insert into accounts(owner_name, balance) values ('ann', 100), ('bob', 100)");
                                Transfers transfers = app.bean(Transfers.class);
                                transfers.move(1, 2, 30);
                                try { transfers.move(1, 2, 30); } catch (IllegalStateException e) { System.out.print("rolled back "); }
                                System.out.print(app.jdbc().queryForList("select balance from accounts order by id", Long.class));
                                System.out.print(" " + app.bean(AccountRepository.class).findByOwnerName("bob").get(0).getBalance());
                            }
                        }
                        """));

        RunResult r = runner.runProject(files, "Main", 30, "256m");
        assertNull(r.error(), () -> "unexpected error: " + r.error() + "\n" + r.output());
        assertEquals("rolled back [70, 130] 130", r.output().strip(), "and not a line of Hibernate or Spring logging");
    }

    @Test
    void showcaseReferenceSolutionPassesEveryHarnessCase() throws IOException {
        Assumptions.assumeTrue(repoPaths.visualRuntimeJar().isPresent(),
                "visual-runtime jar not built");

        Path topic = topicsDir().resolve("algo-max-pair-product");
        String harness = Files.readString(topic.resolve("harness/Main.java"), StandardCharsets.UTF_8);
        String reference = "public class Solution {"
                + "  public int maxPairProduct(int[] nums) {"
                + "    int max1 = Integer.MIN_VALUE, max2 = Integer.MIN_VALUE;"
                + "    int min1 = Integer.MAX_VALUE, min2 = Integer.MAX_VALUE;"
                + "    for (int n : nums) {"
                + "      if (n > max1) { max2 = max1; max1 = n; } else if (n > max2) { max2 = n; }"
                + "      if (n < min1) { min2 = min1; min1 = n; } else if (n < min2) { min2 = n; }"
                + "    }"
                + "    return Math.max(max1 * max2, min1 * min2);"
                + "  }"
                + "}";

        RunResult r = runner.runProject(
                List.of(new ProjectFile("Solution.java", reference), new ProjectFile("Main.java", harness)),
                "Main");
        assertNull(r.error(), () -> "unexpected error: " + r.error());

        List<JsonNode> tests = r.traceEvents().stream()
                .filter(e -> "TEST".equals(e.path("event").asText()))
                .toList();
        assertEquals(6, tests.size(), "six harness cases");
        assertTrue(tests.stream().allMatch(t -> t.path("state").path("passed").asBoolean()),
                "the reference solution passes every case");
    }

    private static Path topicsDir() {
        Path p = Paths.get("").toAbsolutePath();
        while (p != null) {
            Path t = p.resolve("topics");
            if (Files.isDirectory(t)) return t;
            p = p.getParent();
        }
        throw new IllegalStateException("topics/ not found");
    }
}
