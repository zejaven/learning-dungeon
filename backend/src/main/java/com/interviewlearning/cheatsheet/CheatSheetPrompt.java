package com.interviewlearning.cheatsheet;

import com.interviewlearning.lang.ContentLanguages;
import com.interviewlearning.topics.TopicDtos.BossQuestion;
import com.interviewlearning.topics.TopicDtos.TopicDetail;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Builds the cheat-sheet prompt: the contract
 * ({@code prompts/generate-cheatsheet.md}), the languages, the topic's main
 * explanation (the only source of facts), what its lesson drills and its
 * interview questions as context, the learner's note last, and where to write.
 */
public final class CheatSheetPrompt {

    private CheatSheetPrompt() {
    }

    /**
     * @param lessonOutline the lesson's atoms as "title — summary" lines, or null without a lesson
     * @param outputs       the file to write per language, in the order to write them
     */
    public static String build(String contract, TopicDetail topic, List<String> languages, String lessonOutline,
                               String comment, Map<String, Path> outputs) {
        StringBuilder sb = new StringBuilder(contract.strip());
        sb.append("\n\n---\n\nLANGUAGES: ")
                .append(String.join(", ", languages.stream().map(ContentLanguages::displayName).toList()))
                .append(" — write one sheet per language, exactly these, no others. Each sheet is written ")
                .append("from the explanation in its own language.\n");

        sb.append("\n---\n\nTOPIC:\n- id: ").append(topic.id()).append('\n');
        for (String lang : languages) {
            sb.append("- title (").append(lang).append("): ").append(topic.title().label(lang)).append('\n');
        }

        List<BossQuestion> boss = topic.bossFight();
        if (boss != null && !boss.isEmpty()) {
            sb.append("\nINTERVIEW QUESTIONS THIS TOPIC PREPARES FOR (context: the sheet should let the ")
                    .append("reader answer them):\n");
            for (BossQuestion q : boss) {
                sb.append("- ").append(q.text().label(languages.get(0))).append('\n');
            }
        }
        if (lessonOutline != null && !lessonOutline.isBlank()) {
            sb.append("\nWHAT THE TOPIC'S LESSON DRILLS (context only; the facts still come from the ")
                    .append("explanation):\n").append(lessonOutline.strip()).append('\n');
        }

        for (String lang : languages) {
            String source = topic.explanation().get(lang);
            if (source != null) {
                sb.append("\n---\n\nSOURCE EXPLANATION (").append(ContentLanguages.displayName(lang))
                        .append("):\n\n").append(source.strip()).append('\n');
            }
        }

        if (comment != null && !comment.isBlank()) {
            sb.append("\n---\n\nTHE LEARNER ASKS FOR (within the rules above):\n").append(comment.strip())
                    .append('\n');
        }

        sb.append("\n---\n\nOUTPUT FILES (write each sheet exactly here, nothing else):\n");
        outputs.forEach((lang, path) -> sb.append("- ").append(lang).append(": ")
                .append(path.toAbsolutePath()).append('\n'));
        return sb.toString();
    }

    /** The one repair round: the same files, the problems the check found. */
    public static String repair(Map<String, List<String>> problems, Map<String, Path> outputs) {
        StringBuilder sb = new StringBuilder("The cheat sheet(s) you wrote do not pass the check. Fix exactly ")
                .append("these problems by editing the files in place; keep everything else the contract asks ")
                .append("for, and add no new facts.\n");
        problems.forEach((lang, list) -> {
            sb.append("\n").append(outputs.get(lang).toAbsolutePath()).append(":\n");
            list.forEach(p -> sb.append("- ").append(p).append('\n'));
        });
        return sb.toString();
    }
}
