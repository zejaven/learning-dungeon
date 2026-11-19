import visual.VisualPropertyBinding;
import visual.VisualPropertyBinding.View;

public class Playground {
    public static void main(String[] args) {
        // @GetMapping("/customers/me") Customer me() { return repo.find(...); }
        // Jackson serializes every getter: passwordHash, riskScore, mfaSecret.
        VisualPropertyBinding api = VisualPropertyBinding.naive();
        api.getProfile();

        // @JsonIgnore on passwordHash and riskScore -- a denylist.
        // mfaSecret was added to the entity later and nobody annotated it.
        api.responseView(View.JSON_IGNORE);
        api.getProfile();

        // record CustomerResponse(id, displayName, email, emailVerified, creditLimit)
        // An allowlist: a new entity field stays private by default.
        api.responseView(View.DTO);
        api.getProfile();
        api.report();
    }
}
