package com.interviewlearning.generation;

import com.interviewlearning.ai.AiCliService;
import com.interviewlearning.ai.AiTask;
import com.interviewlearning.config.RepoPaths;
import com.interviewlearning.lang.ContentLanguages;
import com.interviewlearning.topics.PrivateDomains;
import com.interviewlearning.theory.TheoryVersionRepository;
import com.interviewlearning.topics.TopicDtos.BossQuestion;
import com.interviewlearning.topics.TopicDtos.Localized;
import com.interviewlearning.topics.TopicDtos.TopicDetail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Builds the GENERATE_ATOMS prompt (prompts/generate-learning-atoms.md + theory
 * source + output path). Shared by the single "Generate lesson" flow and the
 * bulk-generation loop.
 */
@Service
public class AtomsPromptBuilder {

    private static final Logger log = LoggerFactory.getLogger(AtomsPromptBuilder.class);

    private final RepoPaths repoPaths;
    private final TheoryVersionRepository versions;
    private final AiCliService ai;

    /**
     * Overrides the contract for a topic about the candidate. The contract is
     * written for technical theory: it wants 8-15 atoms, code exercises and
     * concepts to discover. Here the "theory" is one prepared answer, and what is
     * worth drilling is its facts, so they come out right when said aloud.
     */
    static final String SELF_DOMAIN = """


            ---

            DOMAIN: me — this lesson is about the CANDIDATE, not about a technology. The source
            explanation below is their own prepared answer to one interview question, with the
            facts it rests on. This overrides the technical instructions in the contract above.
            - Purpose: the learner must be able to say the answer aloud with every fact right.
              Drill the facts in the "Key facts" section and the shape of the two answers.
            - Size: 5 to 8 atoms (not 8-15), the last one still `"capstone": true`; 20 to 40
              exercises in total. Each atom still has at least 1 discovery and 2 practice
              exercises. One atom per group of facts (one job, the timeline, the stack, the
              motivation, the follow-up questions), not one per sentence.
            - Exercise types: `fill_blank` for dates, numbers, names and the key phrases of the
              answer; `match_pairs` for employer and role, employer and stack, question and the
              fact that answers it; `sort_steps` for the chronology and for the order of the
              answer's parts (for a behavioural answer: situation, task, action, result);
              `multiple_choice` and `true_false` for which fact is right and for what to avoid.
            - Do NOT use `predict_output` or `spot_bug`, and put no code in any exercise.
            - Every fact in an exercise, right or wrong option alike, must be checkable against
              the source: the right one is stated there, a wrong one contradicts it. Never
              invent a fact about the candidate to use as the correct answer.
            - A `reveal` teaches why the fact matters to an interviewer or how it fits the
              answer, in two or three sentences. No Mermaid diagrams.
            - Practice exercises are reused later out of context, so each names its context in
              the prompt: "In your answer to 'Tell me about yourself', ...". Write to the
              learner as "you": these are their own facts.
            - Interview wording (the answers, the questions, the key phrases to fill in) stays
              in English in every language; prompts, feedback and reveals follow the LANGUAGES
              block.
            """;

    public AtomsPromptBuilder(RepoPaths repoPaths, TheoryVersionRepository versions, AiCliService ai) {
        this.repoPaths = repoPaths;
        this.versions = versions;
        this.ai = ai;
    }

    /** A full (non-augment) lesson generation from the given theory version. */
    public String buildFull(TopicDetail topic, String provider, int versionNo, List<String> languages) {
        return build(topic, provider, versionNo, explanationOf(topic, versionNo), false, "", null, languages);
    }

    /** The current learning-atoms.json contents, or null if there is no lesson to augment. */
    public String readExistingAtoms(String topicId) {
        Path file = repoPaths.topicDir(topicId).resolve("learning-atoms.json");
        if (!Files.exists(file)) {
            return null;
        }
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8).trim();
            return content.isEmpty() ? null : content;
        } catch (IOException e) {
            log.warn("Could not read existing atoms for augment at {}: {}", file, e.getMessage());
            return null;
        }
    }

    /** Version 1 is the on-disk explanation; 2+ come from the theory_version table. */
    public Localized explanationOf(TopicDetail topic, int versionNo) {
        if (versionNo > 1) {
            return versions.list(topic.id()).stream()
                    .filter(v -> v.versionNo() == versionNo)
                    .findFirst()
                    .map(TheoryVersionRepository.TheoryVersion::texts)
                    .orElse(topic.explanation());
        }
        return topic.explanation();
    }

    public String build(TopicDetail topic, String provider, int versionNo, Localized explanation,
                        boolean augment, String comment, String existingAtoms,
                        List<String> requestedLanguages) {
        // A lesson can only exist in languages the topic itself has content in.
        List<String> languages = ContentLanguages.effective(topic.languages(), requestedLanguages);
        Path promptFile = repoPaths.promptsDir().resolve("generate-learning-atoms.md");
        String contract;
        try {
            contract = Files.readString(promptFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("generate-learning-atoms.md not found at {}: {}", promptFile, e.getMessage());
            contract = "Convert the bilingual theory explanation below into a learning-atoms.json "
                    + "micro-action lesson file: 8-15 knowledge atoms, each with 1-3 prediction-first "
                    + "discovery exercises and 3-6 standalone practice exercises, all bilingual (en/ru), "
                    + "valid JSON written directly to the output path given at the end.";
        }

        String model = ai.modelFor(provider, AiTask.GENERATE_ATOMS);
        Path output = repoPaths.topicDir(topic.id()).resolve("learning-atoms.json");

        StringBuilder sb = new StringBuilder(contract);
        appendLanguages(sb, languages);
        if (PrivateDomains.ME.equals(topic.domainId())) {
            sb.append(SELF_DOMAIN);
        }
        sb.append("\n\n---\n\nTOPIC:\n")
                .append("- id: ").append(topic.id()).append("\n");
        for (String lang : languages) {
            sb.append("- title (").append(lang).append("): ")
                    .append(topic.title().label(lang)).append("\n");
        }

        sb.append("\nVALUES TO SET IN THE JSON:\n")
                .append("- topicId: ").append(topic.id()).append("\n")
                .append("- sourceVersion: ").append(versionNo).append("\n")
                .append("- aiProvider: ").append(provider).append("\n")
                .append("- aiModel: ").append(model == null ? "" : model.trim()).append("\n");

        List<BossQuestion> boss = topic.bossFight();
        if (boss != null && !boss.isEmpty()) {
            sb.append("\nBOSS-FIGHT QUESTIONS (context only — prepare for them, do not restate or include):\n");
            for (BossQuestion q : boss) {
                sb.append("- ").append(q.text().label(languages.get(0))).append("\n");
            }
        }

        if (augment) {
            sb.append("\n---\n\nMODE: AUGMENT AN EXISTING LESSON.\n")
                    .append("A learning-atoms.json already exists for this topic (shown below). Do NOT ")
                    .append("regenerate it from scratch. Keep the existing atoms and their exercises ")
                    .append("intact, and ADD new atoms and/or exercises to satisfy the addition ")
                    .append("requested below. Preserve every existing id unchanged, keep all new ids ")
                    .append("kebab-case and unique across the whole file, keep exactly one capstone ")
                    .append("atom and keep it LAST, and write the full merged JSON (existing + new) to ")
                    .append("the output file. The rest of the contract above still applies to any new ")
                    .append("content.\n\nADDITION TO MAKE:\n").append(comment)
                    .append("\n\n---\n\nEXISTING LEARNING-ATOMS.JSON:\n\n").append(existingAtoms);
        } else if (!comment.isEmpty()) {
            sb.append("\n---\n\nMUST INCLUDE (an extra requirement, NOT the basis for the whole ")
                    .append("lesson): the lesson must definitely cover the following, in addition to ")
                    .append("faithfully covering the full source explanation below:\n").append(comment);
        }

        for (String lang : languages) {
            String source = explanation.get(lang);
            if (source == null) {
                continue; // no text to derive this language's exercises from
            }
            sb.append("\n---\n\nSOURCE EXPLANATION (").append(ContentLanguages.displayName(lang))
                    .append("):\n\n").append(source).append("\n");
        }
        sb.append("\n---\n\nOUTPUT FILE (write the JSON exactly here):\n")
                .append(output.toAbsolutePath());
        return sb.toString();
    }

    /**
     * States exactly which languages the lesson must carry. Always emitted: the
     * contract's "both languages" wording says nothing once more than two
     * languages are possible.
     */
    private void appendLanguages(StringBuilder sb, List<String> languages) {
        String keys = String.join(", ", languages);
        sb.append("\n\n---\n\nLANGUAGES: ")
                .append(languages.stream().map(ContentLanguages::displayName)
                        .collect(java.util.stream.Collectors.joining(", ")))
                .append(" — exactly these, no others. This overrides every bilingual or "
                        + "two-language statement in the contract above.\n")
                .append("- Every localized field in the JSON (text objects and string-list "
                        + "objects alike) must contain exactly these keys: ").append(keys)
                .append(" — omit every other language key.\n")
                .append("- Code, identifiers, and technical tokens stay in English as usual.\n");
    }
}
