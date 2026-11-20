import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A row of the users table. */
class User {
    private Long id;
    private String email;
    private String displayName;
    private String role;
    private String passwordHash;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
}

class UserRepository {
    private final JdbcTemplate jdbc;

    UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    User find(long id) {
        return jdbc.queryForObject(
                "select id, email, display_name, role, password_hash from users where id = ?",
                (rs, n) -> {
                    User u = new User();
                    u.setId(rs.getLong("id"));
                    u.setEmail(rs.getString("email"));
                    u.setDisplayName(rs.getString("display_name"));
                    u.setRole(rs.getString("role"));
                    u.setPasswordHash(rs.getString("password_hash"));
                    return u;
                }, id);
    }

    void save(User u) {
        jdbc.update("update users set email = ?, display_name = ?, role = ?, password_hash = ? where id = ?",
                u.getEmail(), u.getDisplayName(), u.getRole(), u.getPasswordHash(), u.getId());
    }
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
class ProfileController {
    private final UserRepository users;

    ProfileController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/{id}")
    ProfileView get(@PathVariable long id) {
        return ProfileView.of(users.find(id));
    }

    @PatchMapping("/{id}")
    ProfileView update(@PathVariable long id, @Valid @RequestBody ProfileUpdate patch) {
        User user = users.find(id);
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
