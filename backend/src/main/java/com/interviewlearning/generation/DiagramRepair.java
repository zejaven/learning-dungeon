package com.interviewlearning.generation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * The step after a generation that wrote topic content: parse every Mermaid
 * diagram it wrote ({@link MermaidCheck}) and give the broken ones ONE repair
 * round. A broken diagram is not a reason to drop the content, so the result is
 * kept either way; what is still broken is named in the returned line, which
 * goes into the task's final message ("STILL BROKEN" is what the lesson panel
 * shows as a warning).
 */
@Component
public class DiagramRepair {

    private static final Logger log = LoggerFactory.getLogger(DiagramRepair.class);

    /** What the lesson panel looks for to show the result as a warning. */
    public static final String STILL_BROKEN = "STILL BROKEN";

    private final MermaidCheck check;

    public DiagramRepair(MermaidCheck check) {
        this.check = check;
    }

    /**
     * @param paths  the files and folders the run wrote
     * @param accept after the repair round: whether the files still have the
     *               shape the caller needs (a lesson keeps its ids); false puts
     *               the files back as they were before the round
     * @return one line for the final message
     */
    public String run(List<Path> paths, GenerationService.Steps steps, BooleanSupplier accept) throws IOException {
        MermaidCheck.Result first = check.check(paths);
        if (!first.ran()) {
            log.warn("Diagrams not checked: {}", first.why());
            return "Diagrams not checked: " + first.why() + ".";
        }
        if (!first.broken()) {
            return "Diagrams: all parse.";
        }
        if (steps.cancelled()) {
            return "";
        }
        steps.say(first.problems().size() + " diagram(s) do not parse. Asking the AI to fix them...");
        Map<Path, byte[]> backup = new LinkedHashMap<>();
        for (MermaidCheck.Problem p : first.problems()) {
            Path file = Path.of(p.file());
            if (!backup.containsKey(file)) {
                backup.put(file, Files.readAllBytes(file));
            }
        }
        boolean ran = steps.ai(MermaidFixPrompt.build(first.problems()));
        if (!ran || !accept.getAsBoolean()) {
            for (Map.Entry<Path, byte[]> e : backup.entrySet()) {
                Files.write(e.getKey(), e.getValue());
            }
            if (steps.cancelled()) {
                return "";
            }
            log.warn("The diagram repair round {}; restored the files.", ran ? "broke the file" : "failed");
            return "Diagrams: the repair round failed and was rolled back; " + STILL_BROKEN + ": "
                    + describe(first.problems()) + ".";
        }
        MermaidCheck.Result again = check.check(List.copyOf(backup.keySet()));
        if (!again.ran()) {
            return "Diagrams: repaired, but not checked again: " + again.why() + ".";
        }
        int fixed = first.problems().size() - again.problems().size();
        if (!again.broken()) {
            return "Diagrams: fixed " + fixed + " that did not parse.";
        }
        return "Diagrams: fixed " + Math.max(0, fixed) + "; " + STILL_BROKEN + ": "
                + describe(again.problems()) + ".";
    }

    private static String describe(List<MermaidCheck.Problem> problems) {
        return problems.stream()
                .map(p -> Path.of(p.file()).getFileName() + " " + p.where())
                .collect(Collectors.joining("; "));
    }
}
