package com.interviewlearning.api;

import com.interviewlearning.cheatsheet.CheatSheetGenerator;
import com.interviewlearning.cheatsheet.CheatSheetRepository;
import com.interviewlearning.cheatsheet.CheatSheetRepository.CheatSheetView;
import com.interviewlearning.generation.GenerationTask;
import com.interviewlearning.topics.TopicDtos.TopicDetail;
import com.interviewlearning.topics.TopicRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * A topic's cheat sheet: {@code GET} reads it (generated, cut out of a private
 * topic, or the lesson's summaries until one is generated), {@code POST
 * .../generate} starts {@link CheatSheetGenerator} (task key {@code cheat:<id>},
 * the usual {@code /api/topics/generate/{taskId}/events} stream).
 */
@RestController
public class CheatSheetController {

    private final TopicRepository topics;
    private final CheatSheetRepository sheets;
    private final CheatSheetGenerator generator;

    public CheatSheetController(TopicRepository topics, CheatSheetRepository sheets, CheatSheetGenerator generator) {
        this.topics = topics;
        this.sheets = sheets;
        this.generator = generator;
    }

    @GetMapping("/api/topics/{id}/cheatsheet")
    public ResponseEntity<CheatSheetView> read(@PathVariable String id) {
        return topics.getTopic(id).map(sheets::read).map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * @param comment   optional note for the AI
     * @param languages content languages; null/empty = all the topic has
     */
    public record GenerateCheatSheetRequest(String provider, String comment, List<String> languages) {
    }

    @PostMapping("/api/topics/{id}/cheatsheet/generate")
    public ResponseEntity<Map<String, String>> generate(@PathVariable String id,
                                                        @RequestBody GenerateCheatSheetRequest request) {
        TopicDetail topic = topics.getTopic(id).orElse(null);
        if (topic == null) {
            return ResponseEntity.notFound().build();
        }
        String refusal = generator.refusal(topic);
        if (refusal != null) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", refusal));
        }
        String provider = request.provider() == null || request.provider().isBlank()
                ? "claude" : request.provider().trim().toLowerCase();
        try {
            GenerationTask task = generator.start(topic, provider, request.comment(), request.languages());
            return ResponseEntity.ok(Map.of("taskId", task.id(), "key", task.key(), "status", task.status()));
        } catch (IOException e) {
            return ResponseEntity.internalServerError().body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }
}
