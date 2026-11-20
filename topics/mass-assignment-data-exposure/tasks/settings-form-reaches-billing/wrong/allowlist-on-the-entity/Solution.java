import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

@Getter
@Setter
class Address {
    private String street;
    private String city;
}

/** Set by the billing department, never by the customer. */
@Getter
@Setter
class Billing {
    private String plan;
    private long creditLimit;
}

/** A row of the customers table. */
@Getter
@Setter
class Customer {
    private Long id;
    private String displayName;
    private String email;
    private boolean emailVerified;
    private Address address = new Address();
    private Billing billing = new Billing();

    /** A new address has not been confirmed by the customer yet; the same address stays as it was. */
    public void changeEmail(String newEmail) {
        if (!Objects.equals(email, newEmail)) {
            email = newEmail;
            emailVerified = false;
        }
    }
}

@RequiredArgsConstructor
class CustomerRepository {
    private final JdbcTemplate jdbc;

    Customer find(long id) {
        return jdbc.queryForObject(
                "select id, display_name, email, email_verified, street, city, plan, credit_limit"
                        + " from customers where id = ?",
                (rs, n) -> {
                    Customer c = new Customer();
                    c.setId(rs.getLong("id"));
                    c.setDisplayName(rs.getString("display_name"));
                    c.setEmail(rs.getString("email"));
                    c.setEmailVerified(rs.getBoolean("email_verified"));
                    c.getAddress().setStreet(rs.getString("street"));
                    c.getAddress().setCity(rs.getString("city"));
                    c.getBilling().setPlan(rs.getString("plan"));
                    c.getBilling().setCreditLimit(rs.getLong("credit_limit"));
                    return c;
                }, id);
    }

    void save(Customer c) {
        jdbc.update("update customers set display_name = ?, email = ?, email_verified = ?, street = ?, city = ?,"
                        + " plan = ?, credit_limit = ? where id = ?",
                c.getDisplayName(), c.getEmail(), c.isEmailVerified(), c.getAddress().getStreet(),
                c.getAddress().getCity(), c.getBilling().getPlan(), c.getBilling().getCreditLimit(), c.getId());
    }
}

/** What the settings page shows after saving. */
record SettingsView(String displayName, String email, boolean emailVerified, String street, String city) {
    static SettingsView of(Customer c) {
        return new SettingsView(c.getDisplayName(), c.getEmail(), c.isEmailVerified(),
                c.getAddress().getStreet(), c.getAddress().getCity());
    }
}

/**
 * The account settings page. Its HTML form posts displayName, email, address.street and address.city;
 * a field the form leaves out keeps its stored value.
 */
@RestController
@RequestMapping("/customers/{id}")
@RequiredArgsConstructor
class SettingsController {
    private final CustomerRepository customers;

    /** The only fields of Customer the form may change. */
    @InitBinder("customer")
    void bindingRules(WebDataBinder binder) {
        binder.setAllowedFields("displayName", "email", "address.street", "address.city");
    }

    /** Loaded before every request, so the form is bound onto the stored customer. */
    @ModelAttribute("customer")
    Customer load(@PathVariable long id) {
        return customers.find(id);
    }

    @PostMapping("/settings")
    SettingsView save(@ModelAttribute("customer") Customer customer) {
        customers.save(customer);
        return SettingsView.of(customer);
    }
}
