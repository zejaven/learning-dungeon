import java.util.HashMap;
import visual.VisualDeserialization;
import visual.VisualDeserialization.*;

public class Playground {
    public static void main(String[] args) {
        VisualDeserialization lab = VisualDeserialization.lab();

        // The fix: an ObjectInputFilter (JEP 290, Java 9+, backported to 8u121).
        // The stream asks it about EVERY class while resolving the class
        // descriptor -- before an instance exists, so before readObject() or
        // hashCode() of that class can run. An allowlist names what this
        // endpoint legitimately receives and ends with !* to reject the rest.
        // The same pattern works JVM-wide as -Djdk.serialFilter=...
        lab.useFilter("visual.VisualDeserialization$Invoice;!*");

        // The legitimate client still works.
        lab.readAs(lab.serialize(new Invoice("INV-8", 990)), Invoice.class);

        // The gadget payload is refused at its very first class: java.util.HashMap.
        HashMap<Object, Object> payload = new HashMap<>();
        payload.put(new LookupKey(new ChainedTransformer(
                new ConstantTransformer("java.lang.Runtime"),
                new InvokerTransformer("getRuntime"),
                new InvokerTransformer("exec", "calc.exe")), "k"), "v");
        lab.readAs(lab.serialize(payload), Invoice.class);

        lab.report();
    }
}
