import visual.TestKit;

/** Hidden tests for the user JSON endpoints task. */
public class Main {

    private static UserController controller() {
        UserRepository repo = new UserRepository();
        User ann = new User(1, "Ann", "ann@example.com", true, 500,
                "$2a$10$annHash", "JBSWY3DPEHPK3PXP", 12, null);
        User bob = new User(2, "Bob", "bob@example.com", false, 200,
                "$2a$10$bobHash", "KRSXG5CTMVRXEZLU", 87, ann);
        User alex = new User(3, "Alex", "alex@example.com", true, 900,
                "$2a$10$alexHash", "MFRGGZDFMZTWQ2LK", 3, ann);
        repo.save(ann);
        repo.save(bob);
        repo.save(alex);
        return new UserController(repo);
    }

    public static void main(String[] args) {
        TestKit.run(
                TestKit.test("the own profile holds exactly the profile fields",
                        "{\"creditLimit\":500,\"displayName\":\"Ann\",\"email\":\"ann@example.com\","
                                + "\"emailVerified\":true,\"id\":1,\"referredBy\":null}",
                        () -> controller().me(1)),
                TestKit.test("the two-factor secret never leaves the server", false,
                        () -> controller().me(1).contains("JBSWY3DPEHPK3PXP")),
                TestKit.test("an invited user's profile names the referrer and nothing else",
                        "{\"creditLimit\":200,\"displayName\":\"Bob\",\"email\":\"bob@example.com\","
                                + "\"emailVerified\":false,\"id\":2,\"referredBy\":\"Ann\"}",
                        () -> controller().me(2)),
                TestKit.test("the referrer's email does not appear in someone else's profile", false,
                        () -> controller().me(2).contains("ann@example.com")),
                TestKit.test("the dropdown search returns only ids and names",
                        "[{\"displayName\":\"Ann\",\"id\":1},{\"displayName\":\"Alex\",\"id\":3}]",
                        () -> controller().search("a")),
                TestKit.test("a search that matches nobody returns an empty list", "[]",
                        () -> controller().search("zed"))
        );
    }
}
