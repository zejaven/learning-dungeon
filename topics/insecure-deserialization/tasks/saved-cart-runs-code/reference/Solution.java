import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * One line of a cart. A record: deserialization goes through the canonical
 * constructor, so these checks run for blobs too.
 */
record CartLine(String sku, int quantity) implements Serializable {
    CartLine {
        if (sku == null || sku.isBlank()) {
            throw new IllegalArgumentException("sku is required");
        }
        if (quantity < 1 || quantity > 99) {
            throw new IllegalArgumentException("quantity must be 1..99, got " + quantity);
        }
    }
}

/** A shopper's cart, kept between visits. A record for the same reason. */
record CartSession(String userId, List<CartLine> lines) implements Serializable {
    static final int MAX_LINES = 50;

    CartSession {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId is required");
        }
        if (lines.size() > MAX_LINES) {
            throw new IllegalArgumentException("a cart holds at most " + MAX_LINES + " lines");
        }
        lines = new ArrayList<>(lines);
    }

    @Override
    public List<CartLine> lines() {
        return Collections.unmodifiableList(lines);
    }
}

/** Saves carts into the shared session cache and reads them back. */
final class SessionCodec {

    /**
     * Exactly the classes a saved cart is made of; everything else is refused
     * before it is created. The limits sit just above what a real cart needs.
     * An array is matched by its element type: ArrayList keeps its elements in an Object[].
     */
    private static final ObjectInputFilter CART_ONLY = ObjectInputFilter.Config.createFilter(
            "maxdepth=5;maxrefs=500;maxbytes=65536;maxarray=" + CartSession.MAX_LINES
                    + ";CartSession;CartLine;java.util.ArrayList;java.lang.Object;!*");

    static byte[] save(CartSession cart) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(cart);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    /** The cart in the blob, or empty when the blob is not an acceptable cart. */
    static Optional<CartSession> restore(byte[] blob) {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(blob))) {
            in.setObjectInputFilter(CART_ONLY);
            return Optional.of((CartSession) in.readObject());
        } catch (IOException | ClassNotFoundException | ClassCastException e) {
            return Optional.empty();
        }
    }
}
