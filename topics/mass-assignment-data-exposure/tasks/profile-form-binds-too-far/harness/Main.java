import visual.TestKit;

import java.util.List;
import java.util.Map;

/** Hidden tests for the profile form binder task. */
public class Main {

    private static Customer customer() {
        Customer c = new Customer();
        c.setDisplayName("Ann");
        c.setEmail("ann@example.com");
        c.setEmailVerified(false);
        c.setCreditLimit(500);
        c.getAddress().setCity("Riga");
        c.getAddress().setStreet("Brivibas 1");
        return c;
    }

    public static void main(String[] args) {
        TestKit.run(
                TestKit.test("the fields of the profile form are bound",
                        List.of("[address.city, displayName, email]", "Al", "al@example.com", "Oslo"), () -> {
                            Customer c = customer();
                            BindReport r = new FormBinder().bind(c, Map.of(
                                    "displayName", "Al", "email", "al@example.com", "address.city", "Oslo"));
                            return List.of(r.bound().toString(), c.getDisplayName(), c.getEmail(),
                                    c.getAddress().getCity());
                        }),
                TestKit.test("a posted creditLimit leaves the limit unchanged", 500L, () -> {
                    Customer c = customer();
                    new FormBinder().bind(c, Map.of("displayName", "Al", "creditLimit", "1000000"));
                    return c.getCreditLimit();
                }),
                TestKit.test("a posted emailVerified leaves the flag unchanged", false, () -> {
                    Customer c = customer();
                    new FormBinder().bind(c, Map.of("emailVerified", "true"));
                    return c.isEmailVerified();
                }),
                TestKit.test("a class.module.classLoader path is refused",
                        List.of("class.module.classLoader.defaultAssertionStatus"), () -> new FormBinder()
                                .bind(customer(), Map.of("class.module.classLoader.defaultAssertionStatus", "false"))
                                .suppressed()),
                TestKit.test("the same path spelled with a capital C is refused",
                        List.of("Class.module.classLoader.defaultAssertionStatus"), () -> new FormBinder()
                                .bind(customer(), Map.of("Class.module.classLoader.defaultAssertionStatus", "false"))
                                .suppressed()),
                TestKit.test("the same path through a nested object is refused",
                        List.of("address.class.module.classLoader.defaultAssertionStatus"), () -> new FormBinder()
                                .bind(customer(), Map.of(
                                        "address.class.module.classLoader.defaultAssertionStatus", "false"))
                                .suppressed()),
                TestKit.test("the street, which the profile form does not offer, is not changed", "Brivibas 1", () -> {
                    Customer c = customer();
                    new FormBinder().bind(c, Map.of("address.city", "Oslo", "address.street", "Karl Johans 5"));
                    return c.getAddress().getStreet();
                })
        );
    }
}
