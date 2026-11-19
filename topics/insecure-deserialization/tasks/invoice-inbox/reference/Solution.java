import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class LineItem implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String sku;
    private final int quantity;

    LineItem(String sku, int quantity) {
        String problem = problem(sku, quantity);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        this.sku = sku;
        this.quantity = quantity;
    }

    private static String problem(String sku, int quantity) {
        if (sku == null || sku.isBlank()) {
            return "sku is required";
        }
        if (quantity <= 0) {
            return "quantity must be positive: " + quantity;
        }
        return null;
    }

    /** Deserialization does not call the constructor, so its checks are repeated here. */
    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        String problem = problem(sku, quantity);
        if (problem != null) {
            throw new InvalidObjectException(problem);
        }
    }

    String sku() {
        return sku;
    }

    int quantity() {
        return quantity;
    }
}

final class Invoice implements Serializable {
    private static final long serialVersionUID = 1L;
    static final int MAX_LINES = 500;

    private final String id;
    private final ArrayList<LineItem> lines;

    Invoice(String id, List<LineItem> lines) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id is required");
        }
        if (lines.isEmpty() || lines.size() > MAX_LINES) {
            throw new IllegalArgumentException("an invoice has 1.." + MAX_LINES + " lines");
        }
        this.id = id;
        this.lines = new ArrayList<>(lines);
    }

    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        if (id == null || id.isBlank() || lines == null || lines.isEmpty() || lines.size() > MAX_LINES) {
            throw new InvalidObjectException("malformed invoice");
        }
    }

    String id() {
        return id;
    }

    List<LineItem> lines() {
        return Collections.unmodifiableList(lines);
    }
}

/** Reads invoices that partner systems post to the import endpoint as serialized Java objects. */
final class InvoiceReader {

    /*
     * Decided per class BEFORE the stream creates anything: limits first, then
     * exactly the classes an invoice is made of, then reject everything else.
     * java.lang.Object is there because ArrayList.readObject asks the filter
     * about its Object[] backing array. maxarray also covers primitive arrays,
     * which class patterns never match.
     */
    private static final ObjectInputFilter FILTER = ObjectInputFilter.Config.createFilter(
            "maxdepth=5;maxarray=" + Invoice.MAX_LINES + ";maxrefs=2000;maxbytes=65536;"
                    + "Invoice;LineItem;java.util.ArrayList;java.lang.Object;!*");

    private InvoiceReader() {
    }

    static Invoice read(byte[] bytes) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            in.setObjectInputFilter(FILTER);
            Object result = in.readObject();
            if (!(result instanceof Invoice invoice)) {
                throw new InvalidObjectException("not an invoice");
            }
            return invoice;
        }
    }
}
