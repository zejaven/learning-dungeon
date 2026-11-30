package com.interviewlearning.vacancies;

import com.interviewlearning.vacancies.VacancySnapshot.Item;
import com.interviewlearning.vacancies.VacancySnapshot.Vacancy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What of a Job Search App sync is stored: the snapshot replaces everything, so it must be well-formed. */
class VacancySnapshotTest {

    @Test
    void fieldsAreTrimmedAndRepeatsKeepTheirFirstOccurrence() {
        List<Vacancy> clean = VacancySnapshot.clean(List.of(
                new Vacancy(" 17 ", " Acme Ltd ", "  ", null, Arrays.asList(
                        new Item(" hashmap ", " asked in the ad ", ""),
                        new Item("hashmap", "again", null),
                        new Item("  ", "no ref", null),
                        null,
                        new Item("manual-4", null, " Expected at an interview "))),
                new Vacancy("17", "Other", null, false, List.of()),
                new Vacancy("18", "Globex", "Java developer", false, null)));

        assertEquals(2, clean.size());
        Vacancy acme = clean.get(0);
        assertEquals("17", acme.id());
        assertEquals("Acme Ltd", acme.company());
        assertNull(acme.title());
        // Without the field a vacancy counts as current: an older sender knows no other kind.
        assertTrue(acme.active());
        assertEquals(List.of(new Item("hashmap", "asked in the ad", null),
                new Item("manual-4", null, "Expected at an interview")), acme.items());
        assertFalse(clean.get(1).active());
        assertEquals(List.of(), clean.get(1).items());
    }

    @Test
    void aVacancyWithoutAnIdOrACompanyRefusesTheWholeSync() {
        assertThrows(IllegalArgumentException.class,
                () -> VacancySnapshot.clean(List.of(new Vacancy(" ", "Acme", null, true, List.of()))));
        assertThrows(IllegalArgumentException.class,
                () -> VacancySnapshot.clean(List.of(new Vacancy("1", null, null, true, List.of()))));
        // A missing list is not "no vacancies": clearing them all is said with an empty one.
        assertThrows(IllegalArgumentException.class, () -> VacancySnapshot.clean(null));
        assertEquals(List.of(), VacancySnapshot.clean(List.of()));
    }

    @Test
    void longTextIsCutAndTooManyItemsAreRefused() {
        String note = "n".repeat(VacancySnapshot.MAX_NOTE + 10);
        Vacancy v = VacancySnapshot.clean(List.of(new Vacancy("1", "Acme", null, true,
                List.of(new Item("manual-1", "r".repeat(5000), note))))).get(0);
        assertEquals(VacancySnapshot.MAX_NOTE, v.items().get(0).note().length());
        assertEquals(VacancySnapshot.MAX_REASON, v.items().get(0).reason().length());

        List<Item> many = new ArrayList<>();
        for (int i = 0; i <= VacancySnapshot.MAX_ITEMS; i++) {
            many.add(new Item("t" + i, null, null));
        }
        assertThrows(IllegalArgumentException.class,
                () -> VacancySnapshot.clean(List.of(new Vacancy("1", "Acme", null, true, many))));
    }
}
