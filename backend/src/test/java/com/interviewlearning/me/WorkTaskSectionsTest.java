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
}
