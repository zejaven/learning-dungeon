package com.interviewlearning.voice;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * When the words of a recording were spoken, as the voice worker measured them
 * from Whisper's word timestamps, in seconds from the start of the recording.
 * The text itself has the silence cut out; this is what keeps it.
 *
 * @param audioSeconds length of the whole recording
 * @param speechStart  when the first word began
 * @param speechEnd    when the last word ended
 * @param gaps         silences between words of at least a second, in order
 */
public record SpeechTiming(double audioSeconds, double speechStart, double speechEnd, List<Double> gaps) {

    public SpeechTiming {
        gaps = gaps == null ? List.of() : List.copyOf(gaps);
    }

    /** From the first word to the last: how long the answer took to say. */
    public double speechSeconds() {
        return Math.max(0, speechEnd - speechStart);
    }

    /** The worker's {@code timing} object, or null when it sent none (no words were heard). */
    static SpeechTiming fromWorker(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        List<Double> gaps = new ArrayList<>();
        node.path("gaps").forEach(g -> gaps.add(g.asDouble()));
        return new SpeechTiming(node.path("audioSeconds").asDouble(), node.path("speechStart").asDouble(),
                node.path("speechEnd").asDouble(), gaps);
    }
}
