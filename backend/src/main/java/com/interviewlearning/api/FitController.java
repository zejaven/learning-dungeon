package com.interviewlearning.api;

import com.interviewlearning.generation.GenerationTask;
import com.interviewlearning.me.FitCases;
import com.interviewlearning.me.FitService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The "company fit" cases ({@link FitService}): ordered by the Job Search App with a company's
 * deep research, discussed by the candidate problem by problem, turned into a {@code me} lesson.
 *
 * <p>{@code GET /api/fit/cases} is also how the Job Search App learns that this build knows the
 * feature before it orders a case: an older build answers 404.
 */
@RestController
@RequestMapping("/api/fit/cases")
public class FitController {

    private final FitService fit;

    public FitController(FitService fit) {
        this.fit = fit;
    }

    /** A case as lists show it: no research text, no threads. */
    public record CaseSummary(String id, long vacancyId, String company, String role, String mapping,
                              int problems, int accepted, int noMatch, int open, String topicId,
                              boolean hasTopic, String updatedAt) {
    }

    public record SayRequest(String text, String provider, String uiLanguage) {
    }

    public record GenerateRequest(String provider, List<String> languages) {
    }

    @GetMapping
    public List<CaseSummary> list() {
        return fit.all().stream().map(this::summary).toList();
    }

    /** The whole case, threads included, plus whether its lesson exists. */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable String id) {
        return ResponseEntity.of(fit.get(id).map(this::view));
    }

    /** Creates the vacancy's case or brings it up to a new research; the mapping starts in the background. */
    @PostMapping
    public ResponseEntity<?> order(@RequestBody FitService.Order order) {
        try {
            return ResponseEntity.ok(view(fit.order(order)));
        } catch (IllegalArgumentException e) {
            return conflict(e.getMessage());
        } catch (IOException e) {
            return error(e);
        }
    }

    /** Runs the first pass again for the problems that have no thread yet (after it failed). */
    @PostMapping("/{id}/map")
    public ResponseEntity<?> map(@PathVariable String id, @RequestBody(required = false) SayRequest request) {
        try {
            return caseOr404(fit.remap(id, request == null ? null : request.provider(),
                    request == null ? null : request.uiLanguage()));
        } catch (IOException e) {
            return error(e);
        }
    }

    /** The candidate's message; the reply arrives in the case ({@code pending} until then). */
    @PostMapping("/{id}/problems/{problemId}/messages")
    public ResponseEntity<?> say(@PathVariable String id, @PathVariable String problemId,
                                 @RequestBody SayRequest request) {
        try {
            return caseOr404(fit.say(id, problemId, request.text(), request.provider(), request.uiLanguage()));
        } catch (IllegalArgumentException e) {
            return conflict(e.getMessage());
        } catch (IOException e) {
            return error(e);
        }
    }

    @PostMapping("/{id}/problems/{problemId}/accept")
    public ResponseEntity<?> accept(@PathVariable String id, @PathVariable String problemId) {
        try {
            return caseOr404(fit.accept(id, problemId));
        } catch (IllegalArgumentException e) {
            return conflict(e.getMessage());
        } catch (IOException e) {
            return error(e);
        }
    }

    @PostMapping("/{id}/problems/{problemId}/no-match")
    public ResponseEntity<?> noMatch(@PathVariable String id, @PathVariable String problemId) {
        try {
            return caseOr404(fit.noMatch(id, problemId));
        } catch (IllegalArgumentException e) {
            return conflict(e.getMessage());
        } catch (IOException e) {
            return error(e);
        }
    }

    @PostMapping("/{id}/problems/{problemId}/reopen")
    public ResponseEntity<?> reopen(@PathVariable String id, @PathVariable String problemId) {
        try {
            return caseOr404(fit.reopen(id, problemId));
        } catch (IllegalArgumentException e) {
            return conflict(e.getMessage());
        } catch (IOException e) {
            return error(e);
        }
    }

    /** Generates the lesson, or rebuilds it when it exists; answers the task to follow, as any generation. */
    @PostMapping("/{id}/generate")
    public ResponseEntity<?> generate(@PathVariable String id, @RequestBody(required = false) GenerateRequest request) {
        Optional<FitCases.Case> found = fit.get(id);
        if (found.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Optional<String> refusal = fit.generateRefusal(found.get());
        if (refusal.isPresent()) {
            return conflict(refusal.get());
        }
        try {
            GenerationTask task = fit.generate(found.get(), request == null ? null : request.provider(),
                    request == null ? null : request.languages());
            return ResponseEntity.ok(Map.of("taskId", task.id(), "key", task.key(), "status", task.status()));
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /** Deletes the case and its threads; the lesson, if generated, stays a topic. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) throws IOException {
        fit.delete(id);
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<?> caseOr404(Optional<FitCases.Case> found) {
        return found.<ResponseEntity<?>>map(c -> ResponseEntity.ok(view(c))).orElseGet(() -> ResponseEntity.notFound().build());
    }

    private Map<String, Object> view(FitCases.Case fitCase) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("case", fitCase);
        view.put("hasTopic", fit.hasTopic(fitCase));
        return view;
    }

    private CaseSummary summary(FitCases.Case c) {
        return new CaseSummary(c.id, c.vacancyId, c.company, c.role, c.mapping, c.problems.size(),
                count(c, FitCases.ACCEPTED), count(c, FitCases.NO_MATCH),
                c.problems.size() - count(c, FitCases.ACCEPTED) - count(c, FitCases.NO_MATCH),
                c.topicId, fit.hasTopic(c), c.updatedAt);
    }

    private static int count(FitCases.Case c, String status) {
        return (int) c.problems.stream().filter(p -> status.equals(p.status)).count();
    }

    private static ResponseEntity<Map<String, String>> conflict(String message) {
        // the body, not just the status: the client shows this text as the reason
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", String.valueOf(message)));
    }

    private static ResponseEntity<Map<String, String>> error(Exception e) {
        return ResponseEntity.internalServerError().body(Map.of("error", String.valueOf(e.getMessage())));
    }
}
