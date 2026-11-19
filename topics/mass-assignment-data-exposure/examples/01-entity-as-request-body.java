import visual.VisualPropertyBinding;
import visual.VisualPropertyBinding.Target;

public class Playground {
    public static void main(String[] args) {
        // @PatchMapping("/customers/me")
        // Customer update(@RequestBody Customer body) { ... }
        // The profile form only shows displayName and email. The entity has more.
        VisualPropertyBinding api = VisualPropertyBinding.naive();
        api.patchJson(
                "displayName", "Al",
                "emailVerified", "true",
                "creditLimit", "1000000");

        // Same request, but the parameter is now a request DTO:
        // record UpdateProfileRequest(String displayName, String email) {}
        api.bindTo(Target.DTO);
        api.patchJson(
                "displayName", "Al",
                "emailVerified", "true",
                "creditLimit", "1000000");
        api.report();
    }
}
