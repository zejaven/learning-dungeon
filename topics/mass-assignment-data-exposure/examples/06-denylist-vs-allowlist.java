import visual.VisualPropertyBinding;

public class Playground {
    public static void main(String[] args) {
        String tail = ".module.classLoader.resources.context.parent.pipeline.first.";

        // Denylist: only "class.*". The binder also resolves a capitalized
        // "Class" property, so the attacker just changes one letter.
        // (That is why the official workaround listed
        // "class.*", "Class.*", "*.class.*", "*.Class.*".)
        VisualPropertyBinding denylist = VisualPropertyBinding.naive();
        denylist.disallowedFields("class.*");
        denylist.postForm(
                "Class" + tail + "pattern", "<% webshell %>",
                "Class" + tail + "suffix", ".jsp",
                "Class" + tail + "directory", "webapps/ROOT",
                "Class" + tail + "prefix", "shell");
        denylist.report();

        // Allowlist: anything that is not displayName or email is dropped,
        // whatever its spelling.
        VisualPropertyBinding allowlist = VisualPropertyBinding.naive();
        allowlist.allowedFields("displayName", "email");
        allowlist.postForm(
                "class" + tail + "pattern", "<% webshell %>",
                "Class" + tail + "suffix", ".jsp",
                "displayName", "Al");
        allowlist.report();
    }
}
