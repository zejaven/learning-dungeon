import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

@Embeddable
@Getter
@Setter
class Address {
    private String street;
    private String city;
}

/** Set by the billing department, never by the customer. */
@Embeddable
@Getter
@Setter
class Billing {
    private String plan;
    private long creditLimit;
}

/** A row of the customers table. */
@Entity
@Table(name = "customers")
@Getter
@Setter
class Customer {
    @Id
    private Long id;
    private String displayName;
    private String email;
    private boolean emailVerified;
    @Embedded
    private Address address = new Address();
    @Embedded
    private Billing billing = new Billing();

    /** A new address has not been confirmed by the customer yet; the same address stays as it was. */
    public void changeEmail(String newEmail) {
        if (!Objects.equals(email, newEmail)) {
            email = newEmail;
            emailVerified = false;
        }
    }
}

interface CustomerRepository extends JpaRepository<Customer, Long> {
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
        return customers.findById(id).orElseThrow();
    }

    @PostMapping("/settings")
    SettingsView save(@ModelAttribute("customer") Customer customer) {
        customers.save(customer);
        return SettingsView.of(customer);
    }
}
