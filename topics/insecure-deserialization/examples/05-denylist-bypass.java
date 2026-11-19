import java.util.HashMap;
import visual.VisualDeserialization;
import visual.VisualDeserialization.*;

public class Playground {
    public static void main(String[] args) {
        VisualDeserialization lab = VisualDeserialization.lab();

        // After an incident the team bans the class from the advisory. There is
        // no '!*' at the end, so every class the rule does not name is UNDECIDED
        // -- and an UNDECIDED stream filter lets the class through.
        lab.useFilter("!visual.VisualDeserialization$InvokerTransformer");

        // The old payload is stopped...
        HashMap<Object, Object> old = new HashMap<>();
        old.put(new LookupKey(new ChainedTransformer(
                new ConstantTransformer("java.lang.Runtime"),
                new InvokerTransformer("getRuntime"),
                new InvokerTransformer("exec", "calc.exe")), "k"), "v");
        lab.readAs(lab.serialize(old), HashMap.class);

        // ...and the attacker switches to another gadget that reaches the same
        // sink without InvokerTransformer (as Commons Collections 3 did with
        // InstantiateTransformer once InvokerTransformer got blocked).
        HashMap<Object, Object> next = new HashMap<>();
        next.put(new LookupKey(new InstantiateTransformer(
                "com.sun.org.apache.xalan.internal.xsltc.trax.TrAXFilter", "calc.exe"), "k"), "v");
        lab.readAs(lab.serialize(next), HashMap.class);

        // A denylist describes the attacks you already know about.
        lab.report();
    }
}
