package com.interviewlearning.vacancies;

import com.interviewlearning.vacancies.VacancySnapshot.Item;
import com.interviewlearning.vacancies.VacancySnapshot.Vacancy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The vacancies of the last Job Search App sync ({@code vacancy}, {@code vacancy_question}).
 * Nothing here is written by Dungeon itself: the other app owns them, and every sync
 * replaces all of it, so a removed vacancy or question cannot linger.
 */
@Repository
public class VacancyRepository {

    private final JdbcTemplate jdbc;

    public VacancyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores a {@link VacancySnapshot#clean cleaned} snapshot in place of the previous one. */
    @Transactional
    public void replaceAll(List<Vacancy> vacancies) {
        jdbc.update("DELETE FROM vacancy");
        int position = 0;
        for (Vacancy v : vacancies) {
            jdbc.update("INSERT INTO vacancy (id, company, title, active, position) VALUES (?, ?, ?, ?, ?)",
                    v.id(), v.company(), v.title(), v.active(), position++);
            int itemPosition = 0;
            for (Item item : v.items()) {
                jdbc.update("""
                                INSERT INTO vacancy_question (vacancy_id, ref, position, reason, note)
                                VALUES (?, ?, ?, ?, ?)
                                """,
                        v.id(), item.ref(), itemPosition++, item.reason(), item.note());
            }
        }
    }

    public List<Vacancy> list() {
        Map<String, Vacancy> byId = new LinkedHashMap<>();
        Map<String, List<Item>> items = new LinkedHashMap<>();
        jdbc.query("SELECT id, company, title, active FROM vacancy ORDER BY position", rs -> {
            String id = rs.getString("id");
            List<Item> list = new ArrayList<>();
            items.put(id, list);
            byId.put(id, new Vacancy(id, rs.getString("company"), rs.getString("title"),
                    rs.getBoolean("active"), list));
        });
        jdbc.query("SELECT vacancy_id, ref, reason, note FROM vacancy_question ORDER BY vacancy_id, position", rs -> {
            List<Item> list = items.get(rs.getString("vacancy_id"));
            if (list != null) {
                list.add(new Item(rs.getString("ref"), rs.getString("reason"), rs.getString("note")));
            }
        });
        return List.copyOf(byId.values());
    }
}
