import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;


class Address {
    private String street;
    private String city;

    public String getStreet() { return street; }
    public void setStreet(String street) { this.street = street; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
}

/** Set by the billing department, never by the customer. */
class Billing {
    private String plan;
    private long creditLimit;

    public String getPlan() { return plan; }
    public void setPlan(String plan) { this.plan = plan; }
    public long getCreditLimit() { return creditLimit; }
    public void setCreditLimit(long creditLimit) { this.creditLimit = creditLimit; }
}

/** A row of the customers table. */
class Customer {
    private Long id;
    private String displayName;
    private String email;
    private boolean emailVerified;
    private Address address = new Address();
    private Billing billing = new Billing();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public boolean isEmailVerified() { return emailVerified; }
    public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }
    public Address getAddress() { return address; }
    public void setAddress(Address address) { this.address = address; }
    public Billing getBilling() { return billing; }
    public void setBilling(Billing billing) { this.billing = billing; }

    /** A new address has not been confirmed by the customer yet; the same address stays as it was. */
    public void changeEmail(String newEmail) {
        if (!Objects.equals(email, newEmail)) {
            email = newEmail;
            emailVerified = false;
        }
    }
}

class CustomerRepository {
    private final JdbcTemplate jdbc;

    CustomerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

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
class SettingsController {
    private final CustomerRepository customers;

    SettingsController(CustomerRepository customers) {
        this.customers = customers;
    }

    @PostMapping("/settings")
    SettingsView save(@PathVariable long id, @ModelAttribute SettingsForm form) {
        Customer customer = customers.find(id);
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
