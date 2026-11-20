import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A row of the users table. */
@Entity
@Table(name = "users")
@Getter
@Setter
class User {
    @Id
    private Long id;
    private String email;
    private String displayName;
    private String role;
    private String passwordHash;
}

interface UserRepository extends JpaRepository<User, Long> {
}

/** What a user may change about their own profile; nothing else binds. */
record ProfileUpdate(@Email String email, @Size(min = 1, max = 50) String displayName) {
}

/** What the profile endpoints show. */
record ProfileView(long id, String email, String displayName) {
    static ProfileView of(User u) {
        return new ProfileView(u.getId(), u.getEmail(), u.getDisplayName());
    }
}

/** The user's own profile: read it, and change the email or the display name. */
@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
class ProfileController {
    private final UserRepository users;

    @GetMapping("/{id}")
    ProfileView get(@PathVariable long id) {
        return ProfileView.of(users.findById(id).orElseThrow());
    }

    @PatchMapping("/{id}")
    ProfileView update(@PathVariable long id, @Valid @RequestBody ProfileUpdate patch) {
        User user = users.findById(id).orElseThrow();
        if (patch.email() != null) {
            user.setEmail(patch.email());
        }
        if (patch.displayName() != null) {
            user.setDisplayName(patch.displayName());
        }
        users.save(user);
        return ProfileView.of(user);
    }
}
