import visual.TestKit;

import java.util.Map;

/** Hidden tests for the profile PATCH task. */
public class Main {

    private static CustomerRepository repo;

    private static ProfileController fresh() {
        repo = new CustomerRepository();
        repo.save(customer(1L, "Ann", "ann@example.com", true, 500L, "JBSWY3DPEHPK3PXP"));
        repo.save(customer(2L, "Bob", "bob@example.com", false, 200L, "KRSXG5CTMVRXEZLU"));
        return new ProfileController(repo);
    }

    private static Customer customer(Long id, String name, String email, boolean verified, Long limit, String mfa) {
        Customer c = new Customer();
        c.setId(id);
        c.setDisplayName(name);
        c.setEmail(email);
        c.setEmailVerified(verified);
        c.setCreditLimit(limit);
        c.setStatus("ACTIVE");
        c.setPasswordHash("$2a$10$hash" + id);
        c.setMfaSecret(mfa);
        return c;
    }

    private static Customer row(long id) {
        return repo.find(id);
    }

    public static void main(String[] args) {
        TestKit.run(
                TestKit.test("GET me returns exactly the profile fields",
                        "200 {\"creditLimit\":200,\"displayName\":\"Bob\",\"email\":\"bob@example.com\","
                                + "\"emailVerified\":false,\"id\":2,\"status\":\"ACTIVE\"}", () -> {
                            Response r = fresh().me(2);
                            return r.status() + " " + r.body();
                        }),
                TestKit.test("a rename changes the name and answers with the profile fields only",
                        "200 {\"creditLimit\":500,\"displayName\":\"Al\",\"email\":\"ann@example.com\","
                                + "\"emailVerified\":true,\"id\":1,\"status\":\"ACTIVE\"}", () -> {
                            Response r = fresh().updateMe(1, Map.of("displayName", "Al"));
                            return r.status() + " " + r.body();
                        }),
                TestKit.test("a customer cannot raise their own credit limit", "400 500 Ann", () -> {
                    Response r = fresh().updateMe(1, Map.of("displayName", "Al", "creditLimit", 1000000));
                    return r.status() + " " + row(1).getCreditLimit() + " " + row(1).getDisplayName();
                }),
                TestKit.test("a customer cannot mark their own email as verified", "400 false", () -> {
                    Response r = fresh().updateMe(2, Map.of("emailVerified", true));
                    return r.status() + " " + row(2).isEmailVerified();
                }),
                TestKit.test("an id in the body cannot overwrite another customer", "400 Bob Ann", () -> {
                    Response r = fresh().updateMe(1, Map.of("id", 2, "displayName", "X"));
                    return r.status() + " " + row(2).getDisplayName() + " " + row(1).getDisplayName();
                }),
                TestKit.test("a new email address clears the verification", "200 ann@new.example false", () -> {
                    Response r = fresh().updateMe(1, Map.of("email", "ann@new.example"));
                    return r.status() + " " + row(1).getEmail() + " " + row(1).isEmailVerified();
                }),
                TestKit.test("sending the same email again keeps the verification", "200 true", () -> {
                    Response r = fresh().updateMe(1, Map.of("email", "ann@example.com"));
                    return r.status() + " " + row(1).isEmailVerified();
                }),
                TestKit.test("a customer cannot change their own status", "400 ACTIVE", () -> {
                    Response r = fresh().updateMe(2, Map.of("status", "VIP"));
                    return r.status() + " " + row(2).getStatus();
                }),
                TestKit.test("support can block an account", "200 BLOCKED", () -> {
                    Response r = fresh().supportUpdate(2, Map.of("status", "BLOCKED"));
                    return r.status() + " " + row(2).getStatus();
                }),
                TestKit.test("support cannot change the credit limit", "400 500", () -> {
                    Response r = fresh().supportUpdate(1, Map.of("creditLimit", 0));
                    return r.status() + " " + row(1).getCreditLimit();
                }),
                TestKit.test("an unknown field fails the whole request", "400 Ann", () -> {
                    Response r = fresh().updateMe(1, Map.of("displayName", "Z", "nickname", "z"));
                    return r.status() + " " + row(1).getDisplayName();
                })
        );
    }
}
