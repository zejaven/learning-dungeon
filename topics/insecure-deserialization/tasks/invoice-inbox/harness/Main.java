import visual.TestKit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.Serializable;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Hidden tests for the InvoiceReader task. */
public class Main {

    /** What library code ran while a payload was being read. */
    static final List<String> RAN = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        byte[] hugeArray = hugeArrayPayload();
        byte[] deepList = deepListPayload(20_000);
        TestKit.run(
                TestKit.test("a normal invoice is read back", "accepted INV-1: A x2, B x1, C x5", () -> {
                    Invoice invoice = new Invoice("INV-1",
                            List.of(new LineItem("A", 2), new LineItem("B", 1), new LineItem("C", 5)));
                    return read(serialize(invoice));
                }),
                TestKit.test("an invoice with 500 lines, the most allowed, is read back",
                        "accepted INV-500: 500 lines", () -> {
                            List<LineItem> lines = new ArrayList<>();
                            for (int i = 0; i < Invoice.MAX_LINES; i++) {
                                lines.add(new LineItem("SKU-" + i, 1 + i % 7));
                            }
                            return read(serialize(new Invoice("INV-500", lines)));
                        }),
                TestKit.test("a map keyed by a library class is refused before any of its code runs",
                        "refused, ran: []", () -> {
                            Map<Object, String> map = new HashMap<>();
                            map.put(new PriceCacheKey("EUR"), "x");
                            return read(serialize(map));
                        }),
                TestKit.test("a library object hidden among the lines of an invoice is refused before its code runs",
                        "refused, ran: []", () -> {
                            ArrayList<Object> lines = new ArrayList<>();
                            lines.add(new ForgedLineItem("A", 2));
                            lines.add(new AuditHook());
                            return read(forge(new ForgedInvoice("INV-7", lines)));
                        }),
                TestKit.test("a line with a negative quantity is refused", "refused, ran: []", () -> {
                    ArrayList<Object> lines = new ArrayList<>();
                    lines.add(new ForgedLineItem("A", 2));
                    lines.add(new ForgedLineItem("B", -40));
                    return read(forge(new ForgedInvoice("INV-8", lines)));
                }),
                TestKit.test("a line without a sku is refused", "refused, ran: []", () -> {
                    ArrayList<Object> lines = new ArrayList<>();
                    lines.add(new ForgedLineItem(null, 3));
                    return read(forge(new ForgedInvoice("INV-9", lines)));
                }),
                TestKit.test("a tiny payload declaring a two-billion-element array is refused without allocating it",
                        "refused, ran: []", () -> read(hugeArray)),
                TestKit.test("a list nested 20000 levels deep is refused instead of overflowing the stack",
                        "refused, ran: []", () -> read(deepList))
        );
    }

    private static String read(byte[] bytes) {
        RAN.clear();
        try {
            Invoice invoice = InvoiceReader.read(bytes);
            StringBuilder sb = new StringBuilder("accepted ").append(invoice.id()).append(": ");
            List<LineItem> lines = invoice.lines();
            if (lines.size() > 3) {
                sb.append(lines.size()).append(" lines");
            } else {
                for (int i = 0; i < lines.size(); i++) {
                    LineItem line = lines.get(i);
                    sb.append(i == 0 ? "" : ", ").append(line.sku()).append(" x").append(line.quantity());
                }
            }
            return RAN.isEmpty() ? sb.toString() : sb + ", ran: " + RAN;
        } catch (IOException | ClassNotFoundException e) {
            return "refused, ran: " + RAN;
        } catch (Throwable e) {
            return "crashed: " + e.getClass().getSimpleName() + ", ran: " + RAN;
        }
    }

    static byte[] serialize(Object o) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(o);
        }
        return bytes.toByteArray();
    }

    /**
     * Writes the Forged* objects under the class descriptors of Invoice and
     * LineItem, the way an attacker writes a stream by hand: same field names
     * and types, values no constructor would accept.
     */
    static byte[] forge(Object o) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes) {
            @Override
            protected void writeClassDescriptor(ObjectStreamClass desc) throws IOException {
                if (desc.forClass() == ForgedInvoice.class) {
                    desc = ObjectStreamClass.lookup(Invoice.class);
                } else if (desc.forClass() == ForgedLineItem.class) {
                    desc = ObjectStreamClass.lookup(LineItem.class);
                }
                super.writeClassDescriptor(desc);
            }
        }) {
            out.writeObject(o);
        }
        return bytes.toByteArray();
    }

    /** A serialized int[3] whose declared length is patched to about two billion. */
    private static byte[] hugeArrayPayload() throws IOException {
        byte[] bytes = serialize(new int[] {7, 7, 7});
        ByteBuffer.wrap(bytes).putInt(bytes.length - 16, Integer.MAX_VALUE - 16);
        return bytes;
    }

    /** Writing a deep graph recurses too, so it is done on a thread with a large stack. */
    private static byte[] deepListPayload(int depth) throws Exception {
        AtomicReference<Object> result = new AtomicReference<>();
        Thread writer = new Thread(null, () -> {
            try {
                ArrayList<Object> list = new ArrayList<>();
                for (int i = 0; i < depth; i++) {
                    ArrayList<Object> outer = new ArrayList<>();
                    outer.add(list);
                    list = outer;
                }
                result.set(serialize(list));
            } catch (Throwable e) {
                result.set(e);
            }
        }, "deep-writer", 512L * 1024 * 1024);
        writer.start();
        writer.join();
        if (result.get() instanceof Throwable e) {
            throw new IllegalStateException("could not build the deep payload", e);
        }
        return (byte[]) result.get();
    }
}

/** A cache key from a library: computes its hash lazily, which calls into other code. */
class PriceCacheKey implements Serializable {
    private static final long serialVersionUID = 1L;
    private final String currency;

    PriceCacheKey(String currency) {
        this.currency = currency;
    }

    @Override
    public int hashCode() {
        Main.RAN.add("PriceCacheKey.hashCode");
        return currency.hashCode();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PriceCacheKey k && k.currency.equals(currency);
    }
}

/** A library class whose readObject does work as soon as it is read. */
class AuditHook implements Serializable {
    private static final long serialVersionUID = 1L;

    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        Main.RAN.add("AuditHook.readObject");
    }
}

/** Same field names and types as Invoice; written under Invoice's descriptor. */
class ForgedInvoice implements Serializable {
    private final String id;
    private final ArrayList<Object> lines;

    ForgedInvoice(String id, ArrayList<Object> lines) {
        this.id = id;
        this.lines = lines;
    }
}

/** Same field names and types as LineItem; written under LineItem's descriptor. */
class ForgedLineItem implements Serializable {
    private final String sku;
    private final int quantity;

    ForgedLineItem(String sku, int quantity) {
        this.sku = sku;
        this.quantity = quantity;
    }
}
