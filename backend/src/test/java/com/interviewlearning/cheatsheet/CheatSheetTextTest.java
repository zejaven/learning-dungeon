package com.interviewlearning.cheatsheet;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheatSheetTextTest {

    static final String GOOD = """
            ## Definitions
            - **HashMap** — an array of buckets.

            ## How it works
            - **put** — hash, bucket, equals.
            """;

    @Test
    void theStampSaysWhichExplanationTheSheetWasMadeFrom() {
        String hash = CheatSheetText.sourceHash("text\r\nmore\n");
        assertEquals(hash, CheatSheetText.sourceHash("  text\nmore"), "line endings and outer blanks do not count");
        assertNotEquals(hash, CheatSheetText.sourceHash("text\nmore!"));

        String stamped = CheatSheetText.stamp(GOOD, hash);
        assertEquals(hash, CheatSheetText.sourceOf(stamped).orElseThrow());
        assertEquals(GOOD.strip(), CheatSheetText.body(stamped).strip());
        // Stamping again replaces the stamp instead of piling them up.
        String again = CheatSheetText.stamp(stamped, "abc123abc123");
        assertEquals("abc123abc123", CheatSheetText.sourceOf(again).orElseThrow());
        assertEquals(GOOD.strip(), CheatSheetText.body(again).strip());
        assertTrue(CheatSheetText.sourceOf(GOOD).isEmpty());
    }

    @Test
    void aSheetMustStayShortAndPlain() {
        assertEquals(List.of(), CheatSheetText.problems(GOOD));
        assertEquals(1, CheatSheetText.problems("## Only one\n- x").size());
        assertEquals(1, CheatSheetText.problems("").size());
        assertEquals(1, CheatSheetText.problems(GOOD + "x".repeat(CheatSheetText.MAX_CHARS)).size());
        assertEquals(1, CheatSheetText.problems("# Title\n" + GOOD).size());
        assertEquals(1, CheatSheetText.problems(GOOD + "```mermaid\ngraph TD\n```").size());
        assertEquals(1, CheatSheetText.problems(GOOD + "![x](images/a.png)").size());
    }

    @Test
    void aSelfTopicShowsItsShortAnswerAndKeyFactsWhateverTheLanguage() {
        String ru = """
                ## Вопрос
                Расскажите о себе.
                ## Ответ на 30 секунд
                > Short answer.
                ## Ответ на 90 секунд
                > Long answer.
                ## Ключевые факты
                - 2019: Acme
                ## Вопросы вдогонку
                - ...
                """;
        String sheet = CheatSheetText.fromSelfTopic(ru);
        assertTrue(sheet.startsWith("## Ответ на 30 секунд\n\n> Short answer."), sheet);
        assertTrue(sheet.contains("## Ключевые факты\n\n- 2019: Acme"), sheet);
        assertTrue(!sheet.contains("Long answer") && !sheet.contains("Вопросы вдогонку"), sheet);
    }

    @Test
    void aCompanyTopicShowsItsOneMinuteAnswerAndKeyFactsWhereverTheyAre() {
        String en = """
                ## In one minute
                > I know that you...
                ## What the company does
                Things.
                ## Key facts
                - Founded 2016
                """;
        String sheet = CheatSheetText.fromCompanyTopic(en);
        assertEquals("## In one minute\n\n> I know that you...\n\n## Key facts\n\n- Founded 2016", sheet);
        assertNull(CheatSheetText.fromCompanyTopic("no sections"));
    }

    @Test
    void aLessonGivesAStandInFromItsAtomSummaries() throws Exception {
        var atoms = new ObjectMapper().readTree("""
                {"atoms": [
                  {"title": {"en": "Buckets", "ru": "Бакеты"}, "summary": {"en": "An array.", "ru": "Массив."}},
                  {"title": {"en": "Resize"}, "summary": {"en": "At 0.75."}}
                ]}""");
        assertEquals("- **Buckets** — An array.\n- **Resize** — At 0.75.\n", CheatSheetText.fromAtoms(atoms, "en"));
        assertEquals("- **Бакеты** — Массив.\n", CheatSheetText.fromAtoms(atoms, "ru"));
    }
}
