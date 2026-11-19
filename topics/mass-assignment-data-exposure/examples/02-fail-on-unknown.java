import visual.VisualPropertyBinding;
import visual.VisualPropertyBinding.Target;

public class Playground {
    public static void main(String[] args) {
        // A common belief: "turn FAIL_ON_UNKNOWN_PROPERTIES on and extra
        // fields will be rejected". Not when the target is the entity --
        // creditLimit is a known property of Customer.
        VisualPropertyBinding api = VisualPropertyBinding.naive();
        api.failOnUnknownProperties(true);
        api.patchJson("displayName", "Al", "creditLimit", "1000000");

        // With a DTO the key IS unknown, and the setting finally matters:
        // off (the Spring Boot default) -> silently dropped,
        // on -> 400 for the whole request.
        api.bindTo(Target.DTO);
        api.failOnUnknownProperties(false);
        api.patchJson("displayName", "Al", "creditLimit", "1000000");
        api.failOnUnknownProperties(true);
        api.patchJson("displayName", "Al", "creditLimit", "1000000");
        api.report();
    }
}
