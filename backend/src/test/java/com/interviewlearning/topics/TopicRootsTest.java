package com.interviewlearning.topics;

import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.topics.TopicDtos.TopicSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Topics are read from two roots: the public {@code topics/} and the git-ignored {@code topics-private/}. */
class TopicRootsTest {

    @TempDir
    Path repo;

    private RepoPaths paths;
    private TopicRepository topics;

    @BeforeEach
    void setUp() throws IOException {
        paths = new RepoPaths(repo.toString());
        topics = new TopicRepository(paths);
        topic("topics/hashmap", "hashmap", "java", "Public HashMap");
        topic("topics-private/me-intro", "me-intro", "me", "Tell me about yourself");
    }

    @Test
    void aTopicIsFoundInWhicheverRootHoldsIt() {
        assertEquals(repo.resolve("topics/hashmap"), paths.topicDir("hashmap"));
        assertEquals(repo.resolve("topics-private/me-intro"), paths.topicDir("me-intro"));
        assertEquals("me", topics.getTopic("me-intro").orElseThrow().domainId());
    }

    @Test
    void anUnknownIdResolvesIntoThePublicRootAndReadsAsMissing() {
        assertEquals(repo.resolve("topics/nope"), paths.topicDir("nope"));
        assertTrue(topics.getTopic("nope").isEmpty());
    }

    @Test
    void theListMergesBothRoots() {
        assertEquals(List.of("hashmap", "me-intro"),
                topics.listTopics().stream().map(TopicSummary::id).toList());
    }

    @Test
    void thePublicTopicWinsWhenAnIdExistsInBoth() throws IOException {
        topic("topics-private/hashmap", "hashmap", "me", "Private impostor");

        assertEquals(repo.resolve("topics/hashmap"), paths.topicDir("hashmap"));
        List<TopicSummary> listed = topics.listTopics();
        assertEquals(List.of("hashmap", "me-intro"), listed.stream().map(TopicSummary::id).toList());
        assertEquals("java", listed.get(0).domainId());
    }

    @Test
    void onlyThePrivateRootIsPrivate() {
        assertTrue(paths.isPrivate(repo.resolve("topics-private/me-intro/learning-atoms.json")));
        assertTrue(paths.isPrivate(paths.privateTopicsDir()));
        assertFalse(paths.isPrivate(repo.resolve("topics/hashmap/topic.yaml")));
        // A sibling whose name merely starts the same way is not inside it.
        assertFalse(paths.isPrivate(repo.resolve("topics-private-notes/x.md")));
    }

    @Test
    void aMissingPrivateRootIsJustEmpty() throws IOException {
        Path other = Files.createTempDirectory(repo, "bare");
        Files.createDirectories(other.resolve("topics"));
        assertTrue(new TopicRepository(new RepoPaths(other.toString())).listTopics().isEmpty());
    }

    private void topic(String dir, String id, String domainId, String title) throws IOException {
        Path folder = repo.resolve(dir);
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("topic.yaml"),
                "id: " + id + "\nlanguages: [en]\ntitle: " + title + "\ndomainId: " + domainId
                        + "\nmode: theory\n",
                StandardCharsets.UTF_8);
    }
}
