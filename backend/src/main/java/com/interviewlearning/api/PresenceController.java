package com.interviewlearning.api;

import com.interviewlearning.presence.StudyPresence;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Study presence for the owner's voice assistant (see {@link StudyPresence}).
 *
 * <p>Every tab reports itself, a phone or headset browser included (an
 * authenticated remote client): it only says which screen is open and whether
 * the microphone is recording. The summary is read by the Jarvis agent running
 * on this PC, so {@code GET} answers loopback callers only. The address is the
 * real client's: {@code LoopbackForwardedHeaderFilter} has already applied a
 * local proxy's forwarding headers, so a Tailscale Serve client is not loopback.
 */
@RestController
@RequestMapping("/api/presence")
public class PresenceController {

    private final StudyPresence presence;

    public PresenceController(StudyPresence presence) {
        this.presence = presence;
    }

    public record Report(String id, String view, boolean visible, boolean recording, boolean closed) {
    }

    @PostMapping
    public ResponseEntity<Void> report(@RequestBody Report r) {
        try {
            presence.report(r.id(), r.view(), r.visible(), r.recording(), r.closed());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<StudyPresence.Snapshot> snapshot(HttpServletRequest request) {
        if (!isLoopback(request.getRemoteAddr())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(presence.snapshot());
    }

    static boolean isLoopback(String address) {
        if (address == null || address.isBlank()) return false;
        try {
            // A literal address only: getByName on a host name would resolve it.
            if (!address.matches("[0-9.]+|[0-9a-fA-F:.%]+")) return false;
            return InetAddress.getByName(address).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
