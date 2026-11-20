import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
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

/** The part of the address the form may change. */
record AddressForm(String street, String city) {
}

/** Everything the settings form can carry; a parameter that is not here has nothing to bind to. */
record SettingsForm(String displayName, String email, AddressForm address) {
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

    @PostMapping("/settings")
    SettingsView save(@PathVariable long id, @ModelAttribute SettingsForm form) {
        Customer customer = customers.findById(id).orElseThrow();
        if (form.displayName() != null) {
            customer.setDisplayName(form.displayName());
        }
        if (form.email() != null) {
            customer.setEmail(form.email());
            customer.setEmailVerified(false);
        }
        AddressForm address = form.address();
        if (address != null && address.street() != null) {
            customer.getAddress().setStreet(address.street());
        }
        if (address != null && address.city() != null) {
            customer.getAddress().setCity(address.city());
        }
        customers.save(customer);
        return SettingsView.of(customer);
    }
}
