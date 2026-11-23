package com.interviewlearning.me;

import com.interviewlearning.me.ProfileSnapshot.Section;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The profile snapshot is cut into sections that can be picked one by one. */
class ProfileSnapshotTest {

    private static final String PROFILE = """
            ---
            type: candidate-profile
            updated: 2026-11-22
            ---
            # Alex Example — Java Developer

            Вводная строка.

            ## Personal summary
            Backend developer with six years of Java.

            ## Career history
            ### Java Developer — Acme (Wellington, New Zealand)
            2021-03 to 2024-06. Spring Boot, Kafka.

            ### Career break
            2024-07 to 2025-01.

            ## Skills
            Java, SQL
            """;

    private static final String RESUME = """
            Alex Example

            PROFESSIONAL SUMMARY
            Six years of Java.

            CERTIFICATIONS & LICENSURE
            OCP 17
            """;

    private static final String SCREENING = """
            # Ответы на вопросы анкет

            Вступление.

            ### 1. What are your salary expectations?
            A range.

            ### 2. Do you require visa sponsorship?
            No.
            """;

    @Test
    void theProfileSplitsAtItsHeadingsAndAJobIsItsOwnSection() {
        List<Section> s = ProfileSnapshot.parse(PROFILE, "", "");

        assertEquals(List.of("P1", "P2", "P3", "P4", "P5"), s.stream().map(Section::ref).toList());
        assertEquals(List.of(
                "Name and title",
                "Personal summary",
                "Career history › Java Developer — Acme (Wellington, New Zealand)",
                "Career history › Career break",
                "Skills"), s.stream().map(Section::heading).toList());
        assertEquals("2021-03 to 2024-06. Spring Boot, Kafka.", s.get(2).text());
        // The frontmatter is the export's own bookkeeping, not a fact about the candidate.
        assertFalse(s.get(0).text().contains("updated:"), s.get(0).text());
        assertTrue(s.get(0).text().startsWith("# Alex Example"), s.get(0).text());
    }

    @Test
    void theResumeSplitsAtItsCapitalLines() {
        List<Section> s = ProfileSnapshot.parse("", RESUME, "");

        assertEquals(List.of("Header", "PROFESSIONAL SUMMARY", "CERTIFICATIONS & LICENSURE"),
                s.stream().map(Section::heading).toList());
        assertEquals(List.of("R1", "R2", "R3"), s.stream().map(Section::ref).toList());
        assertEquals("OCP 17", s.get(2).text());
    }

    @Test
    void aScreeningAnswerIsNamedByItsQuestionAndTheIntroIsDropped() {
        List<Section> s = ProfileSnapshot.parse("", "", SCREENING);

        assertEquals(List.of("S1", "S2"), s.stream().map(Section::ref).toList());
        assertEquals("Do you require visa sponsorship?", s.get(1).heading());
        assertEquals("No.", s.get(1).text());
    }

    @Test
    void theOutlineNamesSectionsWithoutTheirContent() {
        String outline = ProfileSnapshot.outline(ProfileSnapshot.parse(PROFILE, RESUME, SCREENING));

        assertTrue(outline.contains("candidate-profile.md:\n  P1 — Name and title\n"), outline);
        assertTrue(outline.contains("  S1 — What are your salary expectations?\n"), outline);
        assertFalse(outline.contains("Kafka"), outline);
        assertFalse(outline.contains("A range."), outline);
    }

    @Test
    void anUnsetFolderOrAMissingProfileIsRefusedWithWhatToDo(@TempDir Path dir) throws IOException {
        assertTrue(new ProfileSnapshot("").problem().orElseThrow().contains("me.profile-dir"));
        assertTrue(new ProfileSnapshot(dir.toString()).problem().orElseThrow().contains("candidate-profile.md"));
        assertThrows(IllegalStateException.class, () -> new ProfileSnapshot(dir.toString()).sections());

        // The profile alone is enough: the resume and the screening answers are optional.
        Files.writeString(dir.resolve("candidate-profile.md"), PROFILE, StandardCharsets.UTF_8);
        ProfileSnapshot snapshot = new ProfileSnapshot(dir.toString());
        assertTrue(snapshot.problem().isEmpty());
        assertEquals(5, snapshot.sections().size());
    }
}
