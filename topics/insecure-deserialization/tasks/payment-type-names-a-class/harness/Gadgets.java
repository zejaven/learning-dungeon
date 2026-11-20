import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Records what a gadget would have run. The sinks only write here. */
final class Sink {
    static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());

    static void reset() {
        CALLS.clear();
    }

    static List<String> calls() {
        synchronized (CALLS) {
            return List.copyOf(CALLS);
        }
    }
}

/**
 * An adapter left on the classpath by an old payment SDK. It implements
 * Payment, and its setter evaluates a script.
 */
class ScriptedPayment implements Payment {
    public void setScript(String script) {
        Sink.CALLS.add("eval " + script);
    }
}

/** A reporting library class whose setter opens a connection to the given address. */
class ReportExporter {
    public void setTarget(String target) {
        Sink.CALLS.add("connect " + target);
    }
}
