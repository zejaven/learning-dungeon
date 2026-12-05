import org.springframework.jdbc.core.JdbcTemplate;
import taskkit.TaskApp;
import visual.TestKit;

import java.util.List;

/** Hidden tests: the learner's service as Spring wires it, over in-memory H2 customers and addresses tables. */
public class Main {

    private static JdbcTemplate jdbc;
    private static ImportService service;

    public static void main(String[] args) {
        TaskApp app = TaskApp.start("nightly-import",
                "create table customers (id bigint auto_increment primary key, "
                        + "email varchar(100) not null unique, name varchar(50));"
                        + "create table addresses (id bigint auto_increment primary key, "
                        + "customer_id bigint not null, city varchar(50) not null)",
                Customer.class, Address.class, CustomerRepository.class, AddressRepository.class,
                ImportService.class);
        jdbc = app.jdbc();
        service = app.bean(ImportService.class);

        CustomerRow ann = new CustomerRow("ann@example.com", "Ann", "Tallinn");
        CustomerRow bob = new CustomerRow("bob@example.com", "Bob", "Tartu");
        CustomerRow cid = new CustomerRow("cid@example.com", "Cid", "Narva");
        CustomerRow noCity = new CustomerRow("dan@example.com", "Dan", "");

        TestKit.run(5000,
                TestKit.test("three good rows: report, customers, addresses",
                        List.of("imported 3, failed 0", 3, 3), () -> run(List.of(ann, bob, cid))),
                TestKit.test("a row without a city is counted as failed and leaves no customer behind",
                        List.of("imported 2, failed 1", 2, 2), () -> run(List.of(ann, noCity, bob))),
                TestKit.test("after a mixed batch no customer is left without an address", 0, () -> {
                    run(List.of(noCity, ann, bob));
                    return jdbc.queryForObject("select count(*) from customers c where not exists "
                            + "(select 1 from addresses a where a.customer_id = c.id)", Integer.class);
                }),
                TestKit.test("a broken first row does not stop the rows after it",
                        List.of("imported 2, failed 1", 2, 2), () -> run(List.of(noCity, bob, cid))),
                TestKit.test("a repeated email is counted as failed and the other rows stay",
                        List.of("imported 2, failed 1", 2, 2), () -> run(List.of(ann, bob,
                                new CustomerRow("ann@example.com", "Ann again", "Parnu"))))
        );
    }

    /** Empties both tables, imports the rows, and returns the report and the row counts. */
    private static List<Object> run(List<CustomerRow> rows) {
        jdbc.update("delete from addresses");
        jdbc.update("delete from customers");
        String report;
        try {
            ImportReport r = service.importAll(rows);
            report = "imported " + r.imported() + ", failed " + r.failed();
        } catch (RuntimeException e) {
            report = "importAll threw " + e.getClass().getSimpleName();
        }
        return List.of(report,
                jdbc.queryForObject("select count(*) from customers", Integer.class),
                jdbc.queryForObject("select count(*) from addresses", Integer.class));
    }
}
