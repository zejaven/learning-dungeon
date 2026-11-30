package com.interviewlearning.vacancies;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the Job Search App sends: every vacancy it prepares for, with the questions its
 * picker chose. The snapshot replaces the stored one as a whole, so a vacancy it no longer
 * sends is gone here too. {@link #clean} is the only check it gets.
 */
public final class VacancySnapshot {

    static final int MAX_VACANCIES = 1000;
    static final int MAX_ITEMS = 300;
    static final int MAX_ID = 100;
    static final int MAX_NAME = 300;
    static final int MAX_REF = 200;
    static final int MAX_REASON = 2000;
    /** The same bound as a hand-added question's note: the written answers of an application. */
    static final int MAX_NOTE = 12000;

    private VacancySnapshot() {
    }

    /**
     * @param id      the vacancy's id in the Job Search App
     * @param company the employer's name as the app has it
     * @param active  whether its interviews are still ahead (not hired, declined, rejected or closed)
     */
    public record Vacancy(String id, String company, String title, Boolean active, List<Item> items) {
    }

    /**
     * @param ref    a topic id or a catalogue entry id ({@code manual-N}) the picker chose
     * @param reason why the picker chose it for this vacancy (model-written, shown as plain text)
     * @param note   for an about-me question: what this interview expects, and what was sent to it
     */
    public record Item(String ref, String reason, String note) {
    }

    /**
     * The snapshot trimmed and bounded: blank fields become null, a repeated vacancy or
     * question keeps its first occurrence, over-long text is cut.
     *
     * @throws IllegalArgumentException for a vacancy without an id or a company, or too much of it
     */
    public static List<Vacancy> clean(List<Vacancy> vacancies) {
        if (vacancies == null) {
            throw new IllegalArgumentException("vacancies is missing (send an empty list to clear them).");
        }
        if (vacancies.size() > MAX_VACANCIES) {
            throw new IllegalArgumentException("More than " + MAX_VACANCIES + " vacancies.");
        }
        Map<String, Vacancy> byId = new LinkedHashMap<>();
        for (Vacancy v : vacancies) {
            if (v == null) {
                continue;
            }
            String id = text(v.id(), MAX_ID);
            String company = text(v.company(), MAX_NAME);
            if (id == null || company == null) {
                throw new IllegalArgumentException("Every vacancy needs an id and a company.");
            }
            List<Item> raw = v.items() == null ? List.of() : v.items();
            if (raw.size() > MAX_ITEMS) {
                throw new IllegalArgumentException("Vacancy " + id + " has more than " + MAX_ITEMS + " questions.");
            }
            List<Item> items = new ArrayList<>();
            Set<String> refs = new HashSet<>();
            for (Item item : raw) {
                String ref = item == null ? null : text(item.ref(), MAX_REF);
                if (ref != null && refs.add(ref)) {
                    items.add(new Item(ref, text(item.reason(), MAX_REASON), text(item.note(), MAX_NOTE)));
                }
            }
            byId.putIfAbsent(id, new Vacancy(id, company, text(v.title(), MAX_NAME),
                    !Boolean.FALSE.equals(v.active()), List.copyOf(items)));
        }
        return List.copyOf(byId.values());
    }

    private static String text(String s, int max) {
        String t = s == null ? "" : s.strip();
        return t.isEmpty() ? null : t.length() <= max ? t : t.substring(0, max);
    }
}
