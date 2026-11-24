package com.interviewlearning.api;

import com.interviewlearning.topics.TopicDtos.BossQuestion;
import com.interviewlearning.topics.TopicDtos.TopicDetail;
import com.interviewlearning.voice.SpeechTiming;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The parts of a spoken-answer grading prompt (the {@code me} domain) that
 * depend on WHICH question is asked and HOW the answer was given.
 *
 * <p>The reference is one explanation for the whole topic, written around its
 * main question. Handed to the grader as is, it became a checklist: a follow-up
 * like "what happens if the webhook arrives twice?" was marked down for not
 * naming the employer and the dates. So the grader is told which question this
 * is and which part of the reference is its model answer, and that only the
 * facts answering THIS question are required.
 *
 * <p>Delivery is measured from the recording, not guessed from the words: a
 * long silence is what the candidate needs to train away, and the recogniser
 * cuts it out of the text. An answer with no recording behind it was typed;
 * it is graded on content only and cannot pass ({@link #WRITTEN_SCORE_CAP}).
 */
final class SpokenAnswerGrading {

    /** Only used to estimate a typed answer's length: a recorded one is timed. */
    static final int WORDS_PER_MINUTE = 140;
    /** A silence between words at least this long is a pause an interviewer notices. */
    static final double LONG_PAUSE_SECONDS = 3;
    /** Silence before the first word at least this long is a slow start. */
    static final double SLOW_START_SECONDS = 5;
    /** The highest score a typed answer can get; below the pass mark on purpose. */
    static final int WRITTEN_SCORE_CAP = 5;

    /** Length bands in seconds: the main question gets the full answer, a follow-up a short one. */
    static final int MAIN_MIN = 60, MAIN_MAX = 120, FOLLOW_UP_MIN = 20, FOLLOW_UP_MAX = 60;

    private SpokenAnswerGrading() {
    }

    enum Role { MAIN, FOLLOW_UP }

    /**
     * The first boss question is the topic's main question; the others are its
     * follow-ups. A question that matches none (edited, or from an old topic)
     * is treated as the main one.
     */
    static Role role(Optional<TopicDetail> topic, String question) {
        if (topic.isEmpty() || question == null) {
            return Role.MAIN;
        }
        String asked = normalize(question);
        List<BossQuestion> boss = topic.get().bossFight();
        for (int i = 0; i < boss.size(); i++) {
            for (String text : boss.get(i).text().byLang().values()) {
                if (text != null && normalize(text).equals(asked)) {
                    return i == 0 ? Role.MAIN : Role.FOLLOW_UP;
                }
            }
        }
        return Role.MAIN;
    }

    /** The rules, written for the role of the question. Appended after the grader's intro. */
    static void appendRubric(StringBuilder sb, Role role) {
        sb.append("Judge the answer as it would land in a real screening call. The reference ")
                .append("material below is the candidate's OWN prepared material about this topic and ")
                .append("the facts of their profile: it is the ground truth about this person.\n");
        if (role == Role.MAIN) {
            sb.append("This is the MAIN question of the topic: the 30-second and 90-second answers ")
                    .append("in the reference are its model answers.\n");
        } else {
            sb.append("This is a FOLLOW-UP question, asked after the main one has been answered: ")
                    .append("its model answer is the matching entry under the follow-up questions in ")
                    .append("the reference. The main answer and its key facts are NOT what is asked here, ")
                    .append("and the listener already knows where and when this happened: do not suggest ")
                    .append("adding that context.\n");
        }
        sb.append("- Scope: judge ONLY how well the answer addresses THIS question as asked. ")
                .append("The reference is NOT a checklist. Required are only the facts that answer a ")
                .append("part of this question; leaving one of THOSE out costs points. Context nobody ")
                .append("asked for (the employer, the job title, dates, the rest of the stack) is not ")
                .append("required and its absence costs nothing. If one short clause of context would ")
                .append("clearly help the listener, you MAY suggest it in a separate line starting ")
                .append("\"Could add:\", which does not affect the score.\n")
                .append("- Facts: every date, employer, role, technology, number and name the answer ")
                .append("does mention must agree with the reference. A fact that contradicts it is an ")
                .append("error. A fact the reference does not contain is unverified: point it out, do ")
                .append("not reward it.\n")
                .append("- Structure: a clear line from start to finish. A behavioural question ")
                .append("('tell me about a time...') follows STAR: situation, task, action, result.\n")
                .append("- Length: a spoken answer of ")
                .append(role == Role.MAIN ? MAIN_MIN : FOLLOW_UP_MIN).append(" to ")
                .append(role == Role.MAIN ? MAIN_MAX : FOLLOW_UP_MAX)
                .append(" seconds. The measured length is given after the answer; clearly shorter or ")
                .append("longer costs points.\n")
                .append("- Delivery: when the answer was recorded, its pauses are measured and given ")
                .append("after the answer. A pause of ").append(fmt(LONG_PAUSE_SECONDS))
                .append(" seconds or more mid-answer, or ").append(fmt(SLOW_START_SECONDS))
                .append(" seconds or more before the first word, is noticeable on a call: several of ")
                .append("them cost points, and the review names where the answer stalled.\n")
                .append("- No filler: no generic claims that would fit any candidate, no repetition, ")
                .append("no apologising.\n")
                .append("The wording need not match the reference: a different answer that is true, ")
                .append("structured and the right length is a good answer.\n\n")
                .append("Grade from 0 to 10: 0 = empty or contradicts the facts, 6 = the facts are ")
                .append("right and the question is answered but structure, length or delivery is off, ")
                .append("10 = accurate, structured, the right length, fluent, ready to say on a call.\n")
                .append("Your VERY FIRST line must be exactly `SCORE: <n>/10` where <n> is a single ")
                .append("integer from 0 to 10. Then a blank line, then a short, specific review: ")
                .append("which facts were right, which were wrong or missing FOR THIS QUESTION, what ")
                .append("to change in structure, length and delivery, and one sentence of the answer ")
                .append("rewritten better. Do not create or edit files.\n");
    }

    /** What was measured, appended after the candidate's answer. */
    static void appendMeasurement(StringBuilder sb, String answer, SpeechTiming delivery) {
        int words = answer.isBlank() ? 0 : answer.trim().split("\\s+").length;
        if (delivery == null) {
            sb.append("\nThis answer was TYPED, not spoken: its delivery cannot be judged. Its length ")
                    .append("is estimated: ").append(words).append(" words, about ")
                    .append(Math.round(words * 60.0 / WORDS_PER_MINUTE)).append(" seconds at ")
                    .append(WORDS_PER_MINUTE).append(" words per minute. Grade the content, say in ")
                    .append("the review that the answer has to be spoken to pass, and give at most ")
                    .append(WRITTEN_SCORE_CAP).append("/10.\n");
            return;
        }
        double speech = delivery.speechSeconds();
        List<Double> longPauses = delivery.gaps().stream().filter(g -> g >= LONG_PAUSE_SECONDS).toList();
        double paused = delivery.gaps().stream().mapToDouble(Double::doubleValue).sum();
        sb.append("\nMeasured from the recording: the answer took ").append(Math.round(speech))
                .append(" seconds from the first word to the last (").append(words).append(" words, ")
                .append(speech > 0 ? Math.round(words * 60 / speech) : 0).append(" words per minute). ")
                .append("Silence before the first word: ").append(fmt(delivery.speechStart()))
                .append(" s").append(delivery.speechStart() >= SLOW_START_SECONDS ? " (a slow start)" : "")
                .append(". Pauses of a second or more: ").append(delivery.gaps().size())
                .append(", ").append(Math.round(paused)).append(" s in total");
        if (longPauses.isEmpty()) {
            sb.append("; none of ").append(fmt(LONG_PAUSE_SECONDS)).append(" s or more.\n");
        } else {
            sb.append("; ").append(longPauses.size()).append(" of ").append(fmt(LONG_PAUSE_SECONDS))
                    .append(" s or more, the longest ")
                    .append(fmt(longPauses.stream().mapToDouble(Double::doubleValue).max().orElse(0)))
                    .append(" s.\n");
        }
    }

    private static String normalize(String text) {
        return text.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String fmt(double seconds) {
        double rounded = Math.round(seconds * 10) / 10.0;
        return rounded == Math.rint(rounded) ? String.valueOf((long) rounded) : String.valueOf(rounded);
    }
}
