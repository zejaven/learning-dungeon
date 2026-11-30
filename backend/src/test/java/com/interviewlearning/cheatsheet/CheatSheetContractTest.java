package com.interviewlearning.cheatsheet;

import com.interviewlearning.lang.ContentLanguages;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every {@code topics/<id>/cheatsheet.<lang>.md} in the repository: a
 * registered language the topic has an explanation in, and the shape
 * {@link CheatSheetText#problems} demands (the generator checks the same at
 * creation; this catches a hand edit).
 */
class CheatSheetContractTest {

    private static final Pattern NAME = Pattern.compile("cheatsheet\\.([a-z]+)\\.md");

    @Test
    void everyCheatSheetHasItsLanguageAndShape() throws IOException {
        List<String> failures = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(topicsDir())) {
            for (Path dir : dirs.filter(Files::isDirectory).toList()) {
                try (Stream<Path> files = Files.list(dir)) {
                    for (Path file : files.toList()) {
                        Matcher m = NAME.matcher(file.getFileName().toString());
                        if (!m.matches()) {
                            continue;
                        }
                        String where = dir.getFileName() + "/" + file.getFileName() + ": ";
                        String lang = m.group(1);
                        if (!ContentLanguages.isSupported(lang)) {
                            failures.add(where + "unknown language " + lang);
                        }
                        if (!Files.isRegularFile(dir.resolve("explanation." + lang + ".md"))) {
                            failures.add(where + "the topic has no explanation in " + lang);
                        }
                        String body = CheatSheetText.body(Files.readString(file, StandardCharsets.UTF_8));
                        CheatSheetText.problems(body).forEach(p -> failures.add(where + p));
                    }
                }
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    private static Path topicsDir() {
        Path p = Paths.get("").toAbsolutePath();
        while (p != null) {
            Path t = p.resolve("topics");
            if (Files.isDirectory(t)) return t;
            p = p.getParent();
        }
        throw new IllegalStateException("Could not locate topics/ from " + Paths.get("").toAbsolutePath());
    }
}
