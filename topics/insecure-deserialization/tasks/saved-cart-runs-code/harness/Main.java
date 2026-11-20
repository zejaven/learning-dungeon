import visual.TestKit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;

/** Hidden tests: a real ObjectInputStream and real JDK readObject calls; the gadgets only record. */
public class Main {

    public static void main(String[] args) {
        TestKit.run(2000,
                TestKit.test("a saved cart comes back with its user and lines", List.of("u-1", "A-1x2", "B-7x1"), () -> {
                    CartSession cart = new CartSession("u-1", List.of(new CartLine("A-1", 2), new CartLine("B-7", 1)));
                    return describe(SessionCodec.restore(SessionCodec.save(cart)));
                }),
                TestKit.test("an empty cart comes back empty", List.of("u-2"), () -> {
                    CartSession cart = new CartSession("u-2", List.of());
                    return describe(SessionCodec.restore(SessionCodec.save(cart)));
                }),
                TestKit.test("a full cart of 50 lines comes back whole", "u-3 has 50 lines", () -> {
                    List<CartLine> lines = new ArrayList<>();
                    for (int i = 0; i < CartSession.MAX_LINES; i++) {
                        lines.add(new CartLine("S-" + i, 1 + i % 9));
                    }
                    Optional<CartSession> back = SessionCodec.restore(SessionCodec.save(new CartSession("u-3", lines)));
                    return back.map(c -> c.userId() + " has " + c.lines().size() + " lines").orElse("refused");
                }),
                TestKit.test("a HashMap blob with AuditKey is refused and runs nothing", List.of("refused", List.of()), () -> {
                    Map<Object, Object> map = new HashMap<>();
                    map.put(new AuditKey("calc.exe"), "x");
                    byte[] blob = Forge.write(map);
                    Sink.reset();
                    return List.of(verdict(SessionCodec.restore(blob)), Sink.calls());
                }),
                TestKit.test("a PriorityQueue blob with ReportComparator is refused and runs nothing",
                        List.of("refused", List.of()), () -> {
                            PriorityQueue<Object> queue = new PriorityQueue<>(new ReportComparator("rm -rf /data"));
                            queue.add("a");
                            queue.add("b");
                            byte[] blob = Forge.write(queue);
                            Sink.reset();
                            return List.of(verdict(SessionCodec.restore(blob)), Sink.calls());
                        }),
                TestKit.test("a real cart that carries an unknown library object inside is refused and runs nothing",
                        List.of("refused", List.of()), () -> {
                            CartSession cart = new CartSession("u-4", List.of(new CartLine("A-1", 1)));
                            byte[] blob = Forge.write(cart, o -> {
                                if (!Forge.isLineList(o)) {
                                    return o;
                                }
                                List<Object> poisoned = new ArrayList<>((List<?>) o);
                                poisoned.add(new TemplateRef("http://attacker.example/t.xsl"));
                                return poisoned;
                            });
                            Sink.reset();
                            return List.of(verdict(SessionCodec.restore(blob)), Sink.calls());
                        }),
                TestKit.test("a blob whose line says quantity -5 is refused", "refused", () -> {
                    CartSession cart = new CartSession("u-5", List.of(new CartLine("PATCH-ME", 77)));
                    return verdict(SessionCodec.restore(withQuantity(SessionCodec.save(cart), 77, -5)));
                }),
                TestKit.test("a blob of a cart with 500 lines is refused", "refused", () -> {
                    CartSession cart = new CartSession("u-6", List.of(new CartLine("A-1", 1)));
                    byte[] blob = Forge.write(cart, o -> Forge.isLineList(o)
                            ? new ArrayList<>(Collections.nCopies(500, ((List<?>) o).get(0)))
                            : o);
                    return verdict(SessionCodec.restore(blob));
                })
        );
    }

    private static String verdict(Optional<CartSession> restored) {
        return restored.isPresent() ? "restored" : "refused";
    }

    private static List<String> describe(Optional<CartSession> restored) {
        if (restored.isEmpty()) {
            return List.of("refused");
        }
        List<String> out = new ArrayList<>();
        out.add(restored.get().userId());
        for (CartLine line : restored.get().lines()) {
            out.add(line.sku() + "x" + line.quantity());
        }
        return out;
    }

    /**
     * Rewrites the quantity of the line whose sku is PATCH-ME. Primitive fields are
     * written before object fields, so the int sits right before the sku's TC_STRING.
     */
    private static byte[] withQuantity(byte[] blob, int from, int to) {
        byte[] sku = "PATCH-ME".getBytes();
        for (int i = 0; i + 7 + sku.length <= blob.length; i++) {
            if (readInt(blob, i) != from || blob[i + 4] != 0x74 || blob[i + 6] != sku.length) {
                continue;
            }
            boolean match = true;
            for (int k = 0; k < sku.length; k++) {
                match &= blob[i + 7 + k] == sku[k];
            }
            if (!match) {
                continue;
            }
            byte[] copy = blob.clone();
            copy[i] = (byte) (to >>> 24);
            copy[i + 1] = (byte) (to >>> 16);
            copy[i + 2] = (byte) (to >>> 8);
            copy[i + 3] = (byte) to;
            return copy;
        }
        throw new IllegalStateException("harness: no int quantity before the String sku; keep those two fields");
    }

    private static int readInt(byte[] b, int i) {
        return ((b[i] & 0xff) << 24) | ((b[i + 1] & 0xff) << 16) | ((b[i + 2] & 0xff) << 8) | (b[i + 3] & 0xff);
    }
}
