package com.interviewlearning.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A hand-added me question lands in one of the five me categories, whatever the classifier wrote. */
class MeQuestionCategoryTest {

    @Test
    void onlyAWholeKnownIdIsKept() {
        assertEquals("me-logistics", QuestionController.meCategory("me-logistics"));
        // Pieces of the list are not categories.
        assertEquals("me-experience", QuestionController.meCategory("me"));
        assertEquals("me-experience", QuestionController.meCategory("intro"));
        assertEquals("me-experience", QuestionController.meCategory("me-intro, me-experience"));
        assertEquals("me-experience", QuestionController.meCategory(null));
    }
}
