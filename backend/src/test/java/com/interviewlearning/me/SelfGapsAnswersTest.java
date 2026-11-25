package com.interviewlearning.me;

import com.interviewlearning.generation.TopicPromptBuilder.TopicGenSpec;
import com.interviewlearning.me.ProfileSnapshot.Section;
import com.interviewlearning.me.SelfAnswers.Answer;
import com.interviewlearning.config.RepoPaths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gaps step of a {@code me} generation: what the AI's list of missing facts
 * may contain, and how the candidate's answers come back as profile sections.
 */
class SelfGapsAnswersTest {

    private static final TopicGenSpec SPEC = new TopicGenSpec("How did you secure the payments?", null, null,
            null, null, null, "claude", List.of("en"), "me", null);

    @Test
    void aSuggestionWithoutABasisIsDroppedAndTheListIsBounded() {
        StringBuilder many = new StringBuilder("Here you go:\n{\"gaps\":[");
        many.append("{\"question\":\"How many people worked on it?\",\"why\":\"your share\",\"required\":true,")
                .append("\"suggestion\":\"I was the only author.\",\"basis\":\"all 40 commits are yours\"},")
                .append("{\"question\":\"What was the fraud rate after?\",\"required\":false,")
                .append("\"suggestion\":\"It dropped by 30%.\",\"basis\":null},")
                .append("{\"question\":\"  \",\"suggestion\":\"x\",\"basis\":\"y\"}");
        for (int i = 0; i < 12; i++) {
            many.append(",{\"question\":\"Q").append(i).append("\"}");
        }
        many.append("]}");

        SelfGaps.Result result = SelfGaps.parse(many.toString());

        assertTrue(result.readable());
        assertEquals(SelfGaps.MAX_GAPS, result.gaps().size());
        assertEquals("I was the only author.", result.gaps().get(0).suggestion());
        assertTrue(result.gaps().get(0).required());
        // A guessed figure with nothing behind it never reaches the candidate.
        assertEquals("", result.gaps().get(1).suggestion());
        assertEquals("Q0", result.gaps().get(2).question());
    }

    @Test
    void anUnreadableAnswersFileIsSetAsideNotOverwritten(@TempDir Path repo) throws IOException {
        SelfAnswers answers = new SelfAnswers(new RepoPaths(repo.toString()));
        Path file = repo.resolve("topics-private").resolve(SelfAnswers.FILE);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "[{\"question\": \"Team size?\", \"answer\": \"four\"", StandardCharsets.UTF_8);

        assertEquals(List.of(), answers.all());
        answers.save("Q", List.of(new Answer("Notice period?", "one month", false, false, null, null)));

        // The new answer is kept, and so is every earlier one, in the file set aside.
        assertEquals(List.of("Notice period?"), answers.all().stream().map(Answer::question).toList());
        try (Stream<Path> s = Files.list(file.getParent())) {
            Path aside = s.filter(p -> p.getFileName().toString().startsWith(SelfAnswers.FILE + ".unreadable-"))
                    .findFirst().orElseThrow();
            assertTrue(Files.readString(aside, StandardCharsets.UTF_8).contains("four"));
        }
    }

    @Test
    void aReplyThatIsNotTheListIsUnreadableNotEmpty() {
        assertFalse(SelfGaps.parse("I cannot help with that.").readable());
        assertFalse(SelfGaps.parse("{\"gaps\": \"none\"}").readable());
        assertFalse(SelfGaps.parse(null).readable());
        SelfGaps.Result none = SelfGaps.parse("{\"gaps\":[]}");
        assertTrue(none.readable());
        assertTrue(none.gaps().isEmpty());
    }

    @Test
    void thePromptCarriesTheFactsAndAsksInTheUiLanguage() {
        List<Section> sections = List.of(new Section("P1", "candidate-profile.md", "Summary", "Six years."));

        String ru = SelfGaps.prompt(SPEC, sections, "ru", "## The question\n\nOther wordings here.");

        assertTrue(ru.contains("in Russian"), ru);
        assertTrue(ru.contains("### [candidate-profile.md] Summary\n\nSix years."), ru);
        assertTrue(ru.contains("Other wordings here."), ru);
        assertTrue(SelfGaps.prompt(SPEC, sections, null, "").contains("in English"));
    }

    @Test
    void anEmptyFieldIsNotAnAnswerAndAQuestionAnsweredAgainIsReplaced() {
        List<Answer> first = SelfAnswers.merge(List.of(), List.of(
                new Answer("Team size?", "Three of us.", false, true, null, null),
                new Answer("Fraud rate?", "", true, true, null, null),
                new Answer("Skipped?", "  ", false, false, null, null)), "Q1", "2026-11-25");

        assertEquals(2, first.size());
        assertTrue(first.get(0).approximate());
        assertTrue(first.get(1).unknown());
        // "I don't know" is not an approximate fact.
        assertFalse(first.get(1).approximate());
        assertEquals("Q1", first.get(0).topic());

        List<Answer> second = SelfAnswers.merge(first, List.of(
                new Answer("  team   SIZE? ", "Four.", false, false, null, null)), "Q2", "2026-11-26");

        assertEquals(2, second.size());
        assertEquals("Four.", second.get(0).answer());
        assertEquals("Q2", second.get(0).topic());
    }

    @Test
    void answersBecomeSectionsThatSayHowFarTheyCanBeTrusted() {
        List<Answer> answers = List.of(
                new Answer("Team size?", "Three of us.", false, true, "Q1", "2026-11-25"),
                new Answer("Fraud rate?", "", true, false, "Q2", "2026-11-25"),
                new Answer("Who reviewed?", "The team lead.", false, false, "q1 ", "2026-11-25"));

        List<Section> sections = SelfAnswers.sections(answers);

        assertEquals(List.of("A1", "A2", "A3"), sections.stream().map(Section::ref).toList());
        assertTrue(sections.get(0).text().contains("Approximate"), sections.get(0).text());
        assertTrue(sections.get(1).text().contains("does not know"), sections.get(1).text());
        assertEquals("The team lead.", sections.get(2).text());
        assertEquals(List.of("A1", "A3"), SelfAnswers.refsFor(answers, "Q1"));
        // The picker can name them, and they are not work tasks.
        assertEquals(List.of("A2"), SelfTopicPrompts.picked(sections, "A2").stream().map(Section::ref).toList());
    }

    @Test
    void proceedAndRebuildAreSpelledOutInTheTopicPrompt() {
        List<Section> sections = List.of(new Section("P1", "candidate-profile.md", "Summary", "Six years."));

        String plain = SelfTopicPrompts.topic("CONTRACT", SPEC, "claude", "m", List.of("en"), Map.of(), sections);
        String prompt = SelfTopicPrompts.topic("CONTRACT", SPEC, "claude", "m", List.of("en"), Map.of(), sections,
                new SelfTopicPrompts.Mode(true, "me-stripe", "## The question\n\nHow did you secure it?"));

        assertFalse(plain.contains("PROCEED"), plain);
        assertFalse(plain.contains("REBUILD"), plain);
        assertTrue(prompt.contains("PROCEED: the candidate was shown"), prompt);
        assertTrue(prompt.contains("`topics-private/me-stripe/`"), prompt);
        assertTrue(prompt.contains("How did you secure it?"), prompt);
    }
}
