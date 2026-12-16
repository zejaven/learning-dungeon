package com.interviewlearning.api;

import com.interviewlearning.company.CompanyTopicGenerator;
import com.interviewlearning.topics.TopicDtos.TopicSummary;
import com.interviewlearning.topics.TopicRepository;
import com.interviewlearning.vacancies.VacancyRepository;
import com.interviewlearning.vacancies.VacancySnapshot;
import com.interviewlearning.vacancies.VacancySnapshot.Item;
import com.interviewlearning.vacancies.VacancySnapshot.Vacancy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.interviewlearning.me.FitCases;
import com.interviewlearning.me.FitService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The vacancies the Job Search App prepares for, behind the question tree's company filter.
 * That app owns them: it sends ALL of them on every sync ({@code PUT}), and the tree reads
 * them back ({@code GET}). They live in PostgreSQL only — which companies the user interviews
 * with must not reach a topic file, and so the public repository.
 */
@RestController
@RequestMapping("/api/vacancies")
public class VacancyController {

    private static final Logger log = LoggerFactory.getLogger(VacancyController.class);

    private final VacancyRepository vacancies;
    private final TopicRepository topics;
    private final FitService fit;

    public VacancyController(VacancyRepository vacancies, TopicRepository topics, FitService fit) {
        this.vacancies = vacancies;
        this.topics = topics;
        this.fit = fit;
    }

    public record SyncRequest(List<Vacancy> vacancies) {
    }

    /**
     * @param companyKey     the company as a comparison key: two spellings of one employer filter together
     * @param companyTopicId its topic in the {@code company} domain, when there is one
     */
    public record VacancyDto(String id, String company, String companyKey, String title, boolean active,
                             String companyTopicId, List<Item> items) {
    }

    /** Replaces every stored vacancy with the ones sent; an empty list clears them. */
    @PutMapping
    public ResponseEntity<?> sync(@RequestBody SyncRequest request) {
        List<Vacancy> clean;
        try {
            clean = VacancySnapshot.clean(request == null ? null : request.vacancies());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
        vacancies.replaceAll(clean);
        log.info("Vacancies synced: {}", clean.size());
        return ResponseEntity.ok(Map.of("vacancies", clean.size()));
    }

    @GetMapping
    public List<VacancyDto> list() {
        List<Vacancy> stored;
        try {
            stored = vacancies.list();
        } catch (RuntimeException e) {
            // Without a database the tree simply has no filter.
            log.warn("Could not list vacancies: {}", e.getMessage());
            return List.of();
        }
        List<TopicSummary> all = topics.listTopics();
        // company key -> the company's fit lesson, once it is generated
        Map<String, String> fitTopics = new HashMap<>();
        for (FitCases.Case fitCase : fit.all()) {
            if (fit.hasTopic(fitCase)) {
                fitTopics.put(CompanyTopicGenerator.companyKey(fitCase.company), fitCase.topicId);
            }
        }
        return stored.stream().map(v -> {
            String key = CompanyTopicGenerator.companyKey(v.company());
            return new VacancyDto(v.id(), v.company(), key, v.title(), Boolean.TRUE.equals(v.active()),
                    CompanyTopicGenerator.topicOf(v.company(), all).orElse(null),
                    withFitLesson(v.items(), fitTopics.get(key)));
        }).toList();
    }

    /**
     * The vacancy's items plus its company's fit lesson: that lesson is made here, from a case
     * the Job Search App ordered, so that app's sync does not know its id — and without the link
     * the company filter would hide the one lesson written for that company.
     */
    static List<Item> withFitLesson(List<Item> items, String fitTopicId) {
        if (fitTopicId == null || items.stream().anyMatch(i -> fitTopicId.equals(i.ref()))) {
            return items;
        }
        List<Item> with = new ArrayList<>(items);
        with.add(new Item(fitTopicId, "Company fit: your experience against this company's main problems", null));
        return with;
    }
}
