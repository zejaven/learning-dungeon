package com.interviewlearning.me;

import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.me.ProfileSnapshot.Section;
import com.interviewlearning.me.SelfAnswers.Answer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The stored gaps checks: what a request finds again, and what it no longer asks. */
class SelfGapsCacheTest {

    @TempDir
    Path repo;

    private static SelfGaps.Gap gap(String question) {
        return new SelfGaps.Gap(question, "why", true, "", "");
    }

    @Test
    void aCheckIsFoundAgainByTheSameRequestOnly() {
        SelfGapsCache cache = new SelfGapsCache(new RepoPaths(repo.toString()));
        String key = SelfGapsCache.key("Tell me about yourself", "note", null, "ru");
        cache.put(SelfGapsCache.entry(key, "p1", List.of(gap("Q1")), List.of("C1")));

        // Whitespace and case do not make another question.
        SelfGapsCache.Entry found = cache.get(SelfGapsCache.key("  tell me  about yourself ", "NOTE", "", "ru"))
                .orElseThrow();
        assertEquals(List.of(gap("Q1")), found.gaps());
        assertEquals(List.of("C1"), found.refs());
        assertEquals("p1", found.profile());

        assertTrue(cache.get(SelfGapsCache.key("Tell me about yourself", "another note", null, "ru")).isEmpty());
        assertTrue(cache.get(SelfGapsCache.key("Tell me about yourself", "note", "me-intro", "ru")).isEmpty());
        assertTrue(cache.get(SelfGapsCache.key("Tell me about yourself", "note", null, "en")).isEmpty());
    }

    @Test
    void aNewCheckReplacesTheOldOneAndTheOldestGoFirst() {
        SelfGapsCache cache = new SelfGapsCache(new RepoPaths(repo.toString()));
        cache.put(SelfGapsCache.entry("k", "p1", List.of(gap("old")), List.of()));
        cache.put(SelfGapsCache.entry("k", "p2", List.of(gap("new")), List.of()));
        assertEquals("p2", cache.get("k").orElseThrow().profile());

        for (int i = 0; i < SelfGapsCache.MAX_ENTRIES; i++) {
            cache.put(SelfGapsCache.entry("k" + i, "p", List.of(), List.of()));
        }
        assertTrue(cache.get("k").isEmpty());
        assertTrue(cache.get("k0").isPresent());
    }

    @Test
    void anUnreadableFileReadsAsEmptyAndIsReplaced() throws IOException {
        Path file = repo.resolve("topics-private").resolve(SelfGapsCache.FILE);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{ not json", StandardCharsets.UTF_8);
        SelfGapsCache cache = new SelfGapsCache(new RepoPaths(repo.toString()));
        assertTrue(cache.get("k").isEmpty());
        cache.put(SelfGapsCache.entry("k", "p", List.of(gap("Q")), List.of()));
        assertTrue(cache.get("k").isPresent());
    }

    @Test
    void theProfileHashFollowsTheProfile() {
        List<Section> before = List.of(new Section("C1", "profile", "Experience", "Five years"));
        List<Section> after = List.of(new Section("C1", "profile", "Experience", "Six years"));
        assertEquals(SelfGapsCache.profileHash(before), SelfGapsCache.profileHash(List.copyOf(before)));
        assertNotEquals(SelfGapsCache.profileHash(before), SelfGapsCache.profileHash(after));
    }

    @Test
    void gapsAnsweredSinceAreNotAskedAgain() {
        List<Answer> recorded = List.of(
                new Answer("How many people were on the team?", "Four", false, false, "t", "2026-12-01"),
                new Answer("Which part was yours?", "", true, false, "t", "2026-12-01"));
        List<SelfGaps.Gap> left = SelfGapsCache.unanswered(List.of(
                gap("How many people were on the  team?"), gap("which part was yours?"), gap("Why Kafka?")), recorded);
        assertEquals(List.of(gap("Why Kafka?")), left);
    }
}
