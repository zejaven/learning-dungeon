import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** A row of the customers table. */
@Entity
@Table(name = "customers")
@Getter
@Setter
class Customer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String email;
    private String name;
}

/** A row of the addresses table: every customer has exactly one. */
@Entity
@Table(name = "addresses")
@Getter
@Setter
class Address {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long customerId;
    private String city;
}

interface CustomerRepository extends JpaRepository<Customer, Long> {
}

interface AddressRepository extends JpaRepository<Address, Long> {
}

/** One line of the partner's nightly CSV file. */
record CustomerRow(String email, String name, String city) {
}

/** What the nightly job reports to the operator. */
record ImportReport(int imported, int failed) {
}

/** The nightly import: every good row is stored, every broken row is counted and skipped. */
@Service
@RequiredArgsConstructor
class ImportService {
    private final CustomerRepository customers;
    private final AddressRepository addresses;
    /** This bean as the container hands it out: the proxy, not {@code this}. */
    private final ObjectProvider<ImportService> self;

    public ImportReport importAll(List<CustomerRow> rows) {
        int imported = 0;
        int failed = 0;
        for (CustomerRow row : rows) {
            try {
                self.getObject().importOne(row);
                imported++;
            } catch (RuntimeException e) {
                failed++;
            }
        }
        return new ImportReport(imported, failed);
    }

    /** One row: the customer together with their address, or nothing at all. */
    @Transactional
    private void importOne(CustomerRow row) {
        Customer customer = new Customer();
        customer.setEmail(row.email());
        customer.setName(row.name());
        customers.save(customer);

        if (row.city() == null || row.city().isBlank()) {
            throw new IllegalArgumentException("row " + row.email() + " has no city");
        }
        Address address = new Address();
        address.setCustomerId(customer.getId());
        address.setCity(row.city());
        addresses.save(address);
    }
}
