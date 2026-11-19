import visual.VisualDeserialization;
import visual.VisualDeserialization.Invoice;

public class Playground {
    public static void main(String[] args) {
        VisualDeserialization lab = VisualDeserialization.lab();

        // A client sends an ordinary invoice as Java-serialized bytes.
        byte[] bytes = lab.serialize(new Invoice("INV-7", 4200));

        // The service reads it back. Watch the order of the events: Invoice's
        // own readObject() runs INSIDE ois.readObject(), before readAs() returns
        // and before this line can look at what came out. The constructor is
        // never called -- readObject() is the constructor for objects that
        // arrive as bytes, so any validation has to live there too.
        Invoice invoice = lab.readAs(bytes, Invoice.class);

        System.out.println("Received: " + invoice);
        lab.report();
    }
}
