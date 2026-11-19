package visual;

import org.junit.jupiter.api.Test;
import visual.VisualPropertyBinding.Target;
import visual.VisualPropertyBinding.View;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VisualPropertyBindingTest {

    private static final String VALVE = "class.module.classLoader.resources.context.parent.pipeline.first.";

    private String captureTrace(Runnable body) {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
        try {
            body.run();
        } finally {
            System.setOut(original);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    private static void spring4Shell(VisualPropertyBinding api, String head) {
        String path = head + VALVE.substring("class".length());
        api.postForm(
                path + "pattern", "<% webshell %>",
                path + "suffix", ".jsp",
                path + "directory", "webapps/ROOT",
                path + "prefix", "shell",
                path + "fileDateFormat", "");
    }

    @Test
    void bindingJsonOntoTheEntityMassAssignsServerFields() {
        String out = captureTrace(() -> {
            VisualPropertyBinding api = VisualPropertyBinding.naive();
            api.patchJson("displayName", "Al", "creditLimit", "1000000");
            api.report();
        });
        assertTrue(out.contains("MASS_ASSIGNMENT"), out);
        assertTrue(out.contains("mass-assigned: creditLimit"), out);
        assertTrue(out.contains("mass-assigned fields 1"), out);
    }

    @Test
    void failOnUnknownPropertiesDoesNotStopMassAssignmentOntoTheEntity() {
        String out = captureTrace(() -> {
            VisualPropertyBinding api = VisualPropertyBinding.naive();
            api.failOnUnknownProperties(true);
            api.patchJson("emailVerified", "true");
            api.report();
        });
        assertTrue(out.contains("MASS_ASSIGNMENT"), out);
        assertFalse(out.contains("UNKNOWN_FIELD_REJECTED"), out);
        assertTrue(out.contains("mass-assigned fields 1"), out);
    }

    @Test
    void aDtoDropsOrRejectsServerFieldsDependingOnFailOnUnknown() {
        String out = captureTrace(() -> {
            VisualPropertyBinding api = VisualPropertyBinding.naive();
            api.bindTo(Target.DTO);
            api.patchJson("displayName", "Al", "creditLimit", "1000000");
            api.failOnUnknownProperties(true);
            api.patchJson("displayName", "Al", "creditLimit", "1000000");
            api.report();
        });
        assertTrue(out.contains("UNKNOWN_FIELD_IGNORED"), out);
        assertTrue(out.contains("UNKNOWN_FIELD_REJECTED"), out);
        assertTrue(out.contains("-> 400 (unknown: creditLimit)"), out);
        assertTrue(out.contains("rejected 1, mass-assigned fields 0"), out);
    }

    @Test
    void returningTheEntityLeaksSecretsAndJsonIgnoreMissesNewFields() {
        String out = captureTrace(() -> {
            VisualPropertyBinding api = VisualPropertyBinding.naive();
            api.getProfile();
            api.responseView(View.JSON_IGNORE);
            api.getProfile();
            api.responseView(View.DTO);
            api.getProfile();
            api.report();
        });
        assertTrue(out.contains("response leaks: passwordHash, riskScore, mfaSecret"), out);
        assertTrue(out.contains("-> 200, response leaks: mfaSecret"), out);
        assertTrue(out.contains("RESPONSE_CLEAN"), out);
        assertTrue(out.contains("secret fields exposed 4"), out);
    }

    @Test
    void formBindingMassAssignsUntilAllowedFieldsIsSet() {
        String out = captureTrace(() -> {
            VisualPropertyBinding api = VisualPropertyBinding.naive();
            api.postForm("displayName", "Al", "emailVerified", "true");
            api.allowedFields("displayName", "email");
            api.postForm("displayName", "Al", "creditLimit", "1000000");
            api.report();
        });
        assertTrue(out.contains("mass-assigned: emailVerified"), out);
        assertTrue(out.contains("FIELD_DISALLOWED"), out);
        assertTrue(out.contains("mass-assigned fields 1"), out);
    }

    @Test
    void spring4ShellWritesAWebshellEvenThroughADto() {
        String out = captureTrace(() -> {
            VisualPropertyBinding api = VisualPropertyBinding.naive();
            api.bindTo(Target.DTO);
            spring4Shell(api, "class");
            api.report();
        });
        assertTrue(out.contains("CLASSLOADER_REACHED"), out);
        assertTrue(out.contains("WEBSHELL_WRITTEN"), out);
        assertTrue(out.contains("webapps/ROOT/shell.jsp"), out);
        assertTrue(out.contains("ClassLoader writes 5, webshells 1"), out);
    }

    @Test
    void aCaseSensitiveDenylistIsBypassedButAnAllowlistIsNot() {
        String out = captureTrace(() -> {
            VisualPropertyBinding api = VisualPropertyBinding.naive();
            api.disallowedFields("class.*");
            spring4Shell(api, "Class");
            VisualPropertyBinding fixed = VisualPropertyBinding.naive();
            fixed.allowedFields("displayName", "email");
            spring4Shell(fixed, "class");
            fixed.report();
        });
        assertTrue(out.contains("WEBSHELL_WRITTEN"), out);
        assertTrue(out.contains("FIELD_DISALLOWED"), out);
        assertTrue(out.contains("parameters stopped by the binder 5, ClassLoader writes 0, webshells 0"), out);
    }

    @Test
    void patchedSpringOrJdk8OrAJsonBodyNeverReachTheClassLoader() {
        String out = captureTrace(() -> {
            VisualPropertyBinding patched = VisualPropertyBinding.naive();
            patched.springVersion("5.3.18");
            spring4Shell(patched, "class");
            VisualPropertyBinding jdk8 = VisualPropertyBinding.naive();
            jdk8.jdk(8);
            spring4Shell(jdk8, "class");
            VisualPropertyBinding json = VisualPropertyBinding.naive();
            json.patchJson(VALVE + "suffix", ".jsp");
            json.report();
        });
        assertTrue(out.contains("PROPERTY_PATH_BLOCKED"), out);
        assertTrue(out.contains("UNKNOWN_FIELD_IGNORED"), out);
        assertFalse(out.contains("CLASSLOADER_REACHED"), out);
        assertFalse(out.contains("WEBSHELL_WRITTEN"), out);
    }

    @Test
    void theSecureApiStopsEverything() {
        String out = captureTrace(() -> {
            VisualPropertyBinding api = VisualPropertyBinding.secure();
            api.patchJson("displayName", "Al");
            api.postForm("displayName", "Al", "creditLimit", "1000000");
            spring4Shell(api, "class");
            api.report();
        });
        assertTrue(out.contains("mass-assigned fields 0, secret fields exposed 0"), out);
        assertTrue(out.contains("ClassLoader writes 0, webshells 0"), out);
    }

    @Test
    void simpleMatchFollowsSpringPatterns() {
        assertTrue(VisualPropertyBinding.simpleMatch("class.*", "class.module.x"));
        assertFalse(VisualPropertyBinding.simpleMatch("class.*", "Class.module.x"));
        assertTrue(VisualPropertyBinding.simpleMatch("*.class.*", "a.class.b"));
        assertTrue(VisualPropertyBinding.simpleMatch("displayName", "displayName"));
        assertFalse(VisualPropertyBinding.simpleMatch("displayName", "displayNames"));
    }
}
