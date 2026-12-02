package com.interviewlearning.me;

import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.me.ProfileSnapshot.Section;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * work-tasks.md: the candidate's real tasks join the snapshot as sections of
 * their own, picked one by one and never sent wholesale.
 */
class WorkTaskSectionsTest {

    private static final String PROFILE = """
            # Alex Example — Java Developer

            ## Personal summary
            Backend developer with six years of Java.
            """;

    private static final String WORK_TASKS = """
            ---
            type: work-tasks
            updated: 2026-11-26
            ---
            # Реальные рабочие задачи

            Вступление, которое не является задачей.

            ### PB-463 — RabbitMQ connection recovery

            Acme · 2025-03-27 – 2025-08-22 · значимость 9/10

            I added connection recovery.

            #### How it works

            Publishers retry once.

            ### PB-869 — Restore SIP registration listing

            I restored the listing.
            """;

    @Test
    void eachTaskIsASectionWithItsOwnRefAndItsInnerHeadingsStayInside() {
        List<Section> sections = ProfileSnapshot.parse(PROFILE, "", "", WORK_TASKS);

        List<Section> tasks = sections.stream().filter(ProfileSnapshot::isWorkTask).toList();
        assertEquals(List.of("W1", "W2"), tasks.stream().map(Section::ref).toList());
        assertEquals("PB-463 — RabbitMQ connection recovery", tasks.get(0).heading());
        assertEquals("work-tasks.md", tasks.get(0).source());
        assertTrue(tasks.get(0).text().contains("#### How it works"), tasks.get(0).text());
        assertTrue(tasks.get(0).text().contains("Publishers retry once."), tasks.get(0).text());
        assertFalse(tasks.get(0).text().contains("PB-869"), tasks.get(0).text());
        // The intro above the first task is not content.
        assertFalse(sections.stream().anyMatch(s -> s.text().contains("Вступление")));
    }

    @Test
    void withoutTheFileTheSnapshotIsWhatItWasBefore() {
        assertEquals(ProfileSnapshot.parse(PROFILE, "", ""), ProfileSnapshot.parse(PROFILE, "", "", ""));
        assertTrue(ProfileSnapshot.parse(PROFILE, "", "").stream().noneMatch(ProfileSnapshot::isWorkTask));
    }

    @Test
    void thePickerSeesTaskHeadingsAndIsToldToChooseFew() {
        List<Section> sections = ProfileSnapshot.parse(PROFILE, "", "", WORK_TASKS);
        TopicGenSpec spec = new TopicGenSpec("Tell me about a time you made a system more reliable.", null, null,
                null, null, null, "claude", List.of("en"), "me", null);

        String picker = SelfTopicPrompts.picker(spec, sections);

        assertTrue(picker.contains("W1 — PB-463 — RabbitMQ connection recovery"), picker);
        assertTrue(picker.contains("at most " + SelfTopicPrompts.MAX_WORK_TASKS), picker);
        assertFalse(picker.contains("Publishers retry once."), picker);
    }

    @Test
    void pickedTasksAreCappedAndAnUnreadableAnswerSendsTheProfileWithoutThem() {
        List<Section> sections = new ArrayList<>();
        sections.add(new Section("P1", "candidate-profile.md", "Personal summary", "Six years of Java."));
        for (int i = 1; i <= 10; i++) {
            sections.add(new Section("W" + i, "work-tasks.md", "PB-" + i + " — task", "text " + i));
        }

        List<Section> picked = SelfTopicPrompts.picked(sections, "P1, W1, W2, W3, W4, W5, W6, W7, W8");
        assertEquals(1 + SelfTopicPrompts.MAX_WORK_TASKS, picked.size());
        assertEquals("W6", picked.get(picked.size() - 1).ref());

        assertEquals(List.of("P1"), SelfTopicPrompts.picked(sections, "I cannot help with that.").stream()
                .map(Section::ref).toList());
        assertEquals(List.of("W3"), SelfTopicPrompts.picked(sections, "W3").stream().map(Section::ref).toList());
    }

    @Test
    void theCapKeepsTheTasksThePickerNamedFirstNotTheMostSignificant() {
        List<Section> sections = tasks(10);

        // W9 is the least significant of those named, but named first: it stays, W5 and W6 go.
        List<Section> picked = SelfTopicPrompts.picked(sections, "W9, W1, W2, W1, W42, W3, W4, W5, W6");
        assertEquals(List.of("W1", "W2", "W3", "W4", "W5", "W9"), picked.stream().map(Section::ref).toList());
    }

    @Test
    void aTaskTheQuestionOrItsNoteNamesIsSentWhateverThePickerChose() {
        List<Section> sections = new ArrayList<>();
        sections.add(new Section("P1", "candidate-profile.md", "Personal summary", "Six years of Java."));
        sections.add(new Section("W1", "work-tasks.md", "java-interview-dungeon — Interview trainer", "a"));
        sections.add(new Section("W2", "work-tasks.md", "chat-sync-bot — Telegram–VK bridge", "b"));
        sections.add(new Section("W3", "work-tasks.md", "PB-463 — RabbitMQ connection recovery", "c"));
        sections.add(new Section("W4", "work-tasks.md",
                "stock-price-prediction-bot — Telegram bot predicting stock prices with an LSTM", "d"));
        sections.add(new Section("W5", "work-tasks.md", "dungeon — a one-word key", "e"));
        TopicGenSpec spec = new TopicGenSpec("How much hands-on Python experience do you have?", null, null,
                null, null, null, "claude", List.of("en"), "me",
                "Asked at Acme: tell me about your Stock Price Prediction project; also the PB-463 fix.");

        List<Section> named = SelfTopicPrompts.named(spec, sections);
        assertEquals(List.of("W3", "W4"), named.stream().map(Section::ref).toList());
        List<Section> chosen = SelfTopicPrompts.picked(sections, "W1, P1", named);
        assertEquals(List.of("P1", "W1", "W3", "W4"), chosen.stream().map(Section::ref).toList());
        // An unreadable picker answer still sends them, on top of the safe failure.
        assertEquals(List.of("P1", "W3", "W4"),
                SelfTopicPrompts.picked(sections, "no refs", named).stream().map(Section::ref).toList());
        assertEquals(List.of("P1", "W3", "W4"),
                SelfTopicPrompts.fallback(sections, named).stream().map(Section::ref).toList());

        // A key's generic last word is not needed, a plain one-word key never matches, and words must be whole.
        assertEquals("chat sync", SelfTopicPrompts.keyPhrase("chat-sync-bot — Telegram–VK bridge"));
        assertEquals("", SelfTopicPrompts.keyPhrase("dungeon — a one-word key"));
        assertEquals("pb 463", SelfTopicPrompts.keyPhrase("PB-463 — RabbitMQ connection recovery"));
        TopicGenSpec partial = new TopicGenSpec("Tell me about the PB-4630 work and the dungeon.", null, null,
                null, null, null, "claude", List.of("en"), "me", null);
        assertTrue(SelfTopicPrompts.named(partial, sections).isEmpty());
        assertEquals(List.of("W2"), SelfTopicPrompts.named(new TopicGenSpec("How did the chat sync bot work?",
                null, null, null, null, null, "claude", List.of("en"), "me", null), sections)
                .stream().map(Section::ref).toList());
    }

    @Test
    void aKeyMadeOfTechnologyNamesDoesNotAnswerEveryQuestionAboutThem() {
        List<Section> sections = List.of(
                new Section("W1", "work-tasks.md", "spring-boot-app — Online shop backend", "a"),
                new Section("W2", "work-tasks.md", "spring-security — Login hardening", "b"));
        java.util.function.Function<String, List<String>> named = q -> SelfTopicPrompts.named(
                new TopicGenSpec(q, null, null, null, null, null, "claude", List.of("en"), "me", null), sections)
                .stream().map(Section::ref).toList();

        assertEquals(List.of(), named.apply("How much Spring Boot experience do you have?"));
        assertEquals(List.of(), named.apply("Have you configured Spring Security?"));
        assertEquals(List.of("W1"), named.apply("Tell me about your Spring Boot app."));
        assertEquals(List.of("W1", "W2"), named.apply("Walk me through spring-boot-app and spring-security."));
    }

    @Test
    void namedTasksTakeTheFirstPlacesUnderTheCap() {
        List<Section> sections = tasks(10);
        List<Section> named = List.of(sections.get(10)); // W10

        List<Section> picked = SelfTopicPrompts.picked(sections, "W1, W2, W3, W4, W5, W6, W7", named);
        assertEquals(List.of("W1", "W2", "W3", "W4", "W5", "W10"), picked.stream().map(Section::ref).toList());
    }

    @Test
    void theOutlineShowsEachTasksTechnologiesWithoutTheirDetails() {
        String panel = """
                personal project · 2025-09-23 – 2026-11-11

                #### Architecture
                A Flask app.

                #### Technologies
                Python 3.12, Flask (blueprints, Jinja (templates)), SQLite , RCON, Telegram Bot API.

                #### Scale and difficulty
                About 80 commits.
                """;
        List<Section> sections = List.of(
                new Section("P1", "candidate-profile.md", "Personal summary", "Six years of Java."),
                new Section("W1", "work-tasks.md", "venopolis-control-panel — Web control panel for a server", panel),
                new Section("W2", "work-tasks.md", "PB-1 — a task without the section", "text"));

        String outline = ProfileSnapshot.outline(sections);

        assertTrue(outline.contains("W1 — venopolis-control-panel — Web control panel for a server\n"
                + "      technologies: Python 3.12, Flask, SQLite, RCON, Telegram Bot API.\n"), outline);
        assertTrue(outline.contains("W2 — PB-1 — a task without the section\n"), outline);
        assertFalse(outline.contains("About 80 commits"), outline);
        assertFalse(outline.contains("Six years"), outline);

        // A long line is cut at a comma and says so.
        String many = "#### Technologies\n" + "Library".repeat(1) + ", Lib".repeat(60) + "\n";
        String cut = ProfileSnapshot.technologies(many);
        assertTrue(cut.length() <= ProfileSnapshot.MAX_TECHNOLOGIES + 3, cut);
        assertTrue(cut.endsWith(", Lib, …"), cut);
    }

    private static List<Section> tasks(int n) {
        List<Section> sections = new ArrayList<>();
        sections.add(new Section("P1", "candidate-profile.md", "Personal summary", "Six years of Java."));
        for (int i = 1; i <= n; i++) {
            sections.add(new Section("W" + i, "work-tasks.md", "PB-" + i + " — task", "text " + i));
        }
        return sections;
    }
}
