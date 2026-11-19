import visual.VisualPropertyBinding;

public class Playground {
    public static void main(String[] args) {
        String valve = "class.module.classLoader.resources.context.parent.pipeline.first.";

        // 1. The real fix: Spring 5.3.18 / 5.2.20 (Boot 2.6.6 / 2.5.12).
        VisualPropertyBinding patched = VisualPropertyBinding.naive();
        patched.springVersion("5.3.18");
        patched.postForm(valve + "suffix", ".jsp");

        // 2. Why it was not found for years: JDK 8 has no Class.getModule(),
        //    and class.classLoader itself is blocked since CVE-2010-1622.
        VisualPropertyBinding jdk8 = VisualPropertyBinding.naive();
        jdk8.jdk(8);
        jdk8.postForm(valve + "suffix", ".jsp", "class.classLoader.resources", "x");

        // 3. @RequestBody is not the binder: Jackson reads top-level keys and
        //    never walks a dotted path.
        VisualPropertyBinding json = VisualPropertyBinding.naive();
        json.patchJson(valve + "suffix", ".jsp");

        // 4. Everything together.
        VisualPropertyBinding secure = VisualPropertyBinding.secure();
        secure.patchJson("displayName", "Al", "creditLimit", "1000000");
        secure.postForm("displayName", "Al", valve + "suffix", ".jsp");
        secure.report();
    }
}
