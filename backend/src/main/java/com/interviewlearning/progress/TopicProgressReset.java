package com.interviewlearning.progress;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Forgets what was learned of a topic, for a topic written again under the
 * same id (a {@code me} rebuild). Its answer, its lesson and its Boss Fight
 * reference are new, so a pass earned against the old ones must not carry over:
 * a Boss Fight question keeps its id when it keeps its wording, and the old
 * answer would then count as passed against the new reference.
 *
 * <p>Live Boss Fight answers are superseded, not deleted, as a re-answer
 * supersedes them, so the history stays. Everything else keyed by the topic
 * (lesson answers, lesson completion, the review schedule, missions, code tasks,
 * the topic's completion) is deleted. Kept: the Ask AI log, theory versions and
 * the per-topic review preference, which are not progress.
 */
@Repository
public class TopicProgressReset {

    private final JdbcTemplate jdbc;

    public TopicProgressReset(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void forget(String topicId) {
        jdbc.update("UPDATE boss_fight_answer SET deleted_at = now() WHERE topic_id = ? AND deleted_at IS NULL",
                topicId);
        for (String table : new String[] {"lesson_exercise_answer", "lesson_progress", "review_pool",
                "mission_progress", "code_task_progress", "topic_progress"}) {
            jdbc.update("DELETE FROM " + table + " WHERE topic_id = ?", topicId);
        }
    }
}
