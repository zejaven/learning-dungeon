package com.interviewlearning.presence;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudyPresenceTest {

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final StudyPresence presence = new StudyPresence(now::get);

    @Test
    void nothingOpenAtStart() {
        StudyPresence.Snapshot s = presence.snapshot();
        assertFalse(s.open());
        assertFalse(s.recording());
        assertNull(s.view());
        assertEquals(0, s.tabs());
    }

    @Test
    void anyRecordingTabMeansRecording() {
        presence.report("a", "#/q/hashmap", true, false, false);
        presence.report("b", "#/review", false, true, false);
        StudyPresence.Snapshot s = presence.snapshot();
        assertTrue(s.open());
        assertTrue(s.visible());
        assertTrue(s.recording());
        assertEquals(2, s.tabs());
    }

    @Test
    void theVisibleTabNamesTheView() {
        presence.report("front", "#/q/hashmap", true, false, false);
        now.addAndGet(100);
        presence.report("back", "#/review", false, false, false);
        assertEquals("#/q/hashmap", presence.snapshot().view());
    }

    @Test
    void aSilentTabExpires() {
        presence.report("a", "#/", true, true, false);
        now.addAndGet(StudyPresence.TTL_MS + 1);
        StudyPresence.Snapshot s = presence.snapshot();
        assertFalse(s.open());
        assertFalse(s.recording());
    }

    @Test
    void closingRemovesTheTabAtOnce() {
        presence.report("a", "#/", true, true, false);
        presence.report("a", null, false, false, true);
        assertFalse(presence.snapshot().open());
    }

    @Test
    void stoppingTheRecordingIsSeenAtOnce() {
        presence.report("a", "#/q/x", true, true, false);
        presence.report("a", "#/q/x", true, false, false);
        assertFalse(presence.snapshot().recording());
    }

    @Test
    void longViewsAreCutAndBadIdsRefused() {
        presence.report("a", "#/" + "x".repeat(500), true, false, false);
        assertEquals(StudyPresence.MAX_VIEW, presence.snapshot().view().length());
        assertThrows(IllegalArgumentException.class, () -> presence.report("", "#/", true, false, false));
        assertThrows(IllegalArgumentException.class, () -> presence.report("x".repeat(65), "#/", true, false, false));
    }

    @Test
    void tooManyTabsDropTheOldest() {
        for (int i = 0; i < StudyPresence.MAX_CLIENTS + 5; i++) {
            now.incrementAndGet();
            presence.report("t" + i, "#/", false, false, false);
        }
        assertEquals(StudyPresence.MAX_CLIENTS, presence.snapshot().tabs());
    }
}
