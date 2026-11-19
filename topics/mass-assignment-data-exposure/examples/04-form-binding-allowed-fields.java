import visual.VisualPropertyBinding;

public class Playground {
    public static void main(String[] args) {
        // @PostMapping("/customers/me")
        // String update(@ModelAttribute Customer form) { ... }
        // Form and query parameters go through WebDataBinder, not Jackson,
        // so FAIL_ON_UNKNOWN_PROPERTIES has nothing to say here.
        VisualPropertyBinding api = VisualPropertyBinding.naive();
        api.postForm("displayName", "Al", "emailVerified", "true", "nickname", "al");

        // @InitBinder
        // void init(WebDataBinder binder) {
        //     binder.setAllowedFields("displayName", "email");
        // }
        api.allowedFields("displayName", "email");
        api.postForm("displayName", "Al", "emailVerified", "true", "creditLimit", "1000000");
        api.report();
    }
}
