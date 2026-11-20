import com.fasterxml.jackson.annotation.JsonIgnore;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.beans.PropertyDescriptor;
import java.util.Arrays;

/** A row of the users table. */
class User {
    private Long id;
    private String email;
    private String displayName;
    private String role;
    @JsonIgnore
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

/** The user's own profile: read it, and change the email or the display name. */
@RestController
@RequestMapping("/users")
class ProfileController {
    private final UserRepository users;

    ProfileController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/{id}")
    User get(@PathVariable long id) {
        return users.find(id);
    }

    @PatchMapping("/{id}")
    User update(@PathVariable long id, @RequestBody User patch) {
        User user = users.find(id);
        BeanUtils.copyProperties(patch, user, absentProperties(patch));
        users.save(user);
        return user;
    }

    /** The properties the client left out of the PATCH, so they keep their stored values. */
    private static String[] absentProperties(Object source) {
        BeanWrapper src = new BeanWrapperImpl(source);
        return Arrays.stream(src.getPropertyDescriptors())
                .map(PropertyDescriptor::getName)
                .filter(name -> src.getPropertyValue(name) == null)
                .toArray(String[]::new);
    }
}
