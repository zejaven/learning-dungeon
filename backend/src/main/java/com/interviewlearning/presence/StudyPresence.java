package com.interviewlearning.presence;

import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * What the open tabs of the app are doing, for the owner's voice assistant
 * (Jarvis). Jarvis hears everything said in the room; while the learner talks
 * to this app's voice input, those words are for the app, not for Jarvis, and
 * while a study session is open, questions read aloud are study material.
 *
 * <p>Each tab reports itself ({@code POST /api/presence}): on every change and
 * as a heartbeat. A tab that has not reported for {@link #TTL_MS} is gone
 * (closed, asleep, offline). The Jarvis agent on this PC reads the summary
 * ({@code GET /api/presence}, loopback only). Nothing is stored on disk.
 */
@Component
public class StudyPresence {

    /** Three missed heartbeats of the frontend (2 s each). */
    public static final long TTL_MS = 6_000;
    /** A route is a short hash like {@code #/q/hashmap}; anything longer is cut. */
    static final int MAX_VIEW = 200;
    /** More tabs than this is a bug or abuse; the oldest are dropped. */
    static final int MAX_CLIENTS = 32;

    /** One tab, as it last reported. */
    record Client(String view, boolean visible, boolean recording, long seenAt) {
    }

    /**
     * The summary Jarvis reads.
     *
     * @param open      at least one tab is alive
     * @param visible   at least one live tab is in front (not minimised or in a background tab)
     * @param recording at least one live tab is recording the microphone for its voice input
     * @param view      the route of the tab most recently reported visible, else of the latest one
     * @param tabs      live tabs
     */
    public record Snapshot(boolean open, boolean visible, boolean recording, String view, int tabs) {
    }

    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    public StudyPresence() {
        this(System::currentTimeMillis);
    }

    StudyPresence(LongSupplier clock) {
        this.clock = clock;
    }

    /** A tab's report; {@code closed} removes it at once (the page is being unloaded). */
    public void report(String id, String view, boolean visible, boolean recording, boolean closed) {
        if (id == null || id.isBlank() || id.length() > 64) {
            throw new IllegalArgumentException("bad tab id");
        }
        if (closed) {
            clients.remove(id);
            return;
        }
        String v = view == null ? "" : view.length() > MAX_VIEW ? view.substring(0, MAX_VIEW) : view;
        clients.put(id, new Client(v, visible, recording, clock.getAsLong()));
        prune();
        while (clients.size() > MAX_CLIENTS) {
            clients.entrySet().stream()
                    .min(Comparator.comparingLong(e -> e.getValue().seenAt()))
                    .ifPresent(e -> clients.remove(e.getKey()));
        }
    }

    public Snapshot snapshot() {
        prune();
        var live = clients.values();
        Client latest = live.stream()
                .max(Comparator.<Client>comparingInt(c -> c.visible() ? 1 : 0)
                        .thenComparingLong(Client::seenAt))
                .orElse(null);
        return new Snapshot(
                !live.isEmpty(),
                live.stream().anyMatch(Client::visible),
                live.stream().anyMatch(Client::recording),
                latest == null ? null : latest.view(),
                live.size());
    }

    private void prune() {
        long now = clock.getAsLong();
        clients.values().removeIf(c -> now - c.seenAt() > TTL_MS);
    }
}
