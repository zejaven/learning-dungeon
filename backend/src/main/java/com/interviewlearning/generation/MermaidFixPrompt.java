package com.interviewlearning.generation;

import java.util.List;

/**
 * The prompt of the one repair round for diagrams that Mermaid cannot parse.
 * Standalone (no theory, no contract): it only edits files the AI has just
 * written, which keeps the round cheap. The pitfalls listed are the ones found
 * in this repository's topics; {@code prompts/mermaid-guide.md} has them too.
 */
public final class MermaidFixPrompt {

    private MermaidFixPrompt() {
    }

    public static String build(List<MermaidCheck.Problem> problems) {
        StringBuilder sb = new StringBuilder();
        sb.append("You have just written the files below. The app then parsed every Mermaid diagram in them with ")
                .append("Mermaid 11 (mermaid.parse, the call the app makes before drawing). The diagrams listed ")
                .append("below FAIL to parse, so the learner sees their raw source instead of a diagram.\n\n")
                .append("Fix each listed diagram so that it parses and still shows the same thing, in place, in ")
                .append("its file. Change nothing else in the files: no other diagram, no prose, no ids. In a ")
                .append(".json file the diagram is inside a JSON string, so keep it a valid JSON string ")
                .append("(newlines as \\n) and keep the file valid JSON. If the same diagram exists in another ")
                .append("language, fix that one as well only if it is listed.\n\n")
                .append("Common causes:\n")
                .append("- `;` inside a sequence message or note ends the statement: `A->>B: UPDATE x; COMMIT` ")
                .append("breaks. Use a comma or \"then\", or write it as #59;.\n")
                .append("- `+`/`-` on an arrow activate the TARGET and deactivate the SENDER: `A-->>-B` ")
                .append("deactivates A. Use `deactivate B` on its own line, or drop the activations.\n")
                .append("- ER attribute with two keys: `bigint id FK, UK` (comma and space), never `FK_UK`.\n")
                .append("- Labels with ( ) [ ] { } : # or quotes in a flowchart node: quote the label, ")
                .append("`A[\"text (x)\"]`.\n")
                .append("- Reserved words as ids (end, graph, subgraph, class) in flowcharts: rename the id.\n");
        for (MermaidCheck.Problem p : problems) {
            sb.append("\n---\n\nFILE: ").append(p.file()).append("\n")
                    .append("WHERE: ").append(p.where()).append("\n")
                    .append("ERROR:\n").append(p.error()).append("\n")
                    .append("DIAGRAM:\n```mermaid\n").append(p.source()).append("\n```\n");
        }
        return sb.toString();
    }
}
