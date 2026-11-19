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
        if (sku == null || sku.isBlank()) {
            throw new IllegalArgumentException("sku is required");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive: " + quantity);
        }
        this.sku = sku;
        this.quantity = quantity;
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

    String id() {
        return id;
    }

    List<LineItem> lines() {
        return Collections.unmodifiableList(lines);
    }
}

/** Reads invoices that partner systems post to the import endpoint as serialized Java objects. */
final class InvoiceReader {

    // Security review, last year: block the gadget classes from the advisories.
    private static final ObjectInputFilter FILTER = ObjectInputFilter.Config.createFilter(
            "!org.apache.commons.collections.functors.*;"
                    + "!org.apache.commons.collections4.functors.*;"
                    + "!com.sun.rowset.JdbcRowSetImpl;"
                    + "!org.codehaus.groovy.runtime.*");

    private InvoiceReader() {
    }

    static Invoice read(byte[] bytes) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            in.setObjectInputFilter(FILTER);
            Object result = in.readObject();
            if (!(result instanceof Invoice invoice)) {
                throw new InvalidObjectException("not an invoice: " + result.getClass().getName());
            }
            return invoice;
        }
    }
}
