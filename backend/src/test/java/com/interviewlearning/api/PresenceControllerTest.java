package com.interviewlearning.api;

import com.interviewlearning.presence.StudyPresence;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresenceControllerTest {

    private final StudyPresence presence = new StudyPresence();
    private final PresenceController controller = new PresenceController(presence);

    private static MockHttpServletRequest from(String address) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr(address);
        return r;
    }

    @Test
    void theSummaryIsForThisPcOnly() {
        controller.report(new PresenceController.Report("a", "#/", true, true, false));
        var local = controller.snapshot(from("127.0.0.1"));
        assertEquals(200, local.getStatusCode().value());
        assertTrue(local.getBody().recording());
        assertEquals(200, controller.snapshot(from("0:0:0:0:0:0:0:1")).getStatusCode().value());
        assertEquals(403, controller.snapshot(from("100.101.244.27")).getStatusCode().value());
        assertEquals(403, controller.snapshot(from("192.168.1.5")).getStatusCode().value());
    }

    @Test
    void aBadReportIsRefused() {
        assertEquals(400, controller.report(new PresenceController.Report("", "#/", true, false, false))
                .getStatusCode().value());
        assertEquals(204, controller.report(new PresenceController.Report("a", "#/", true, false, false))
                .getStatusCode().value());
    }

    @Test
    void hostNamesAreNotResolved() {
        // "dead" and "cafe" are hex digits only: a loose literal check once let such names reach DNS.
        for (String name : new String[]{"localhost", "dead", "cafe", ""}) {
            assertEquals(403, controller.snapshot(from(name)).getStatusCode().value(), name);
        }
        assertEquals(200, controller.snapshot(from("::ffff:127.0.0.1")).getStatusCode().value());
    }
}
