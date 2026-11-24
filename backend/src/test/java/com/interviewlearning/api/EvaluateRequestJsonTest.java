package com.interviewlearning.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.interviewlearning.api.AssistantController.EvaluateRequest;
import com.interviewlearning.voice.SpeechTiming;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The evaluation request is read by Spring's JSON converter. A request type it
 * cannot build makes Spring answer 415 to every Boss Fight answer, in every
 * domain, and the frontend only shows "grading failed".
 */
class EvaluateRequestJsonTest {

    // Built as Spring Boot builds it (parameter-names module included).
    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json().build();

    @Test
    void springCanReadTheRequest() {
        assertTrue(new MappingJackson2HttpMessageConverter(mapper)
                .canRead(EvaluateRequest.class, MediaType.APPLICATION_JSON));
    }

    @Test
    void aRecordedAnswerCarriesItsTimingAndATypedOneNone() throws Exception {
        EvaluateRequest spoken = mapper.readValue("{\"topicId\": \"me-x\", \"question\": \"Q\", \"answer\": \"A\", "
                + "\"lang\": \"ru\", \"provider\": null, \"delivery\": {\"audioSeconds\": 30, \"speechStart\": 1.5, "
                + "\"speechEnd\": 28, \"gaps\": [1.2]}}", EvaluateRequest.class);
        assertEquals(new SpeechTiming(30, 1.5, 28, List.of(1.2)), spoken.delivery());

        EvaluateRequest typed = mapper.readValue(
                "{\"topicId\": \"hashmap\", \"question\": \"Q\", \"answer\": \"A\", \"lang\": \"en\"}",
                EvaluateRequest.class);
        assertNull(typed.delivery());
    }
}
