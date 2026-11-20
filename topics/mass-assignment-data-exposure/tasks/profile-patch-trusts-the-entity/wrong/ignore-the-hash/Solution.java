import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.beans.PropertyDescriptor;
import java.util.Arrays;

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
    @JsonIgnore
    private String passwordHash;
}

interface UserRepository extends JpaRepository<User, Long> {
}

/** The user's own profile: read it, and change the email or the display name. */
@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
class ProfileController {
    private final UserRepository users;

    @GetMapping("/{id}")
    User get(@PathVariable long id) {
        return users.findById(id).orElseThrow();
    }

    @PatchMapping("/{id}")
    User update(@PathVariable long id, @RequestBody User patch) {
        User user = users.findById(id).orElseThrow();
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
