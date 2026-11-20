import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;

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

/** A library cache key that computes its hash by running a command. Entry point: HashMap.readObject. */
final class AuditKey implements Serializable {
    private static final long serialVersionUID = 1L;
    private final String command;

    AuditKey(String command) {
        this.command = command;
    }

    @Override
    public int hashCode() {
        Sink.CALLS.add("exec " + command);
        return 42;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AuditKey k && k.command.equals(command);
    }
}

/** A library comparator that evaluates a script. Entry point: PriorityQueue.readObject. */
final class ReportComparator implements Comparator<Object>, Serializable {
    private static final long serialVersionUID = 1L;
    private final String script;

    ReportComparator(String script) {
        this.script = script;
    }

    @Override
    public int compare(Object a, Object b) {
        Sink.CALLS.add("eval " + script);
        return 0;
    }
}

/** A library class whose own readObject loads a remote template. Nobody named it in the report. */
final class TemplateRef implements Serializable {
    private static final long serialVersionUID = 1L;
    private final String url;

    TemplateRef(String url) {
        this.url = url;
    }

    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        Sink.CALLS.add("load " + url);
    }
}

/** Writes an object graph, letting the attacker swap any object on the way out. */
final class Forge extends ObjectOutputStream {
    private final UnaryOperator<Object> swap;

    private Forge(OutputStream out, UnaryOperator<Object> swap) throws IOException {
        super(out);
        this.swap = swap;
        enableReplaceObject(true);
    }

    @Override
    protected Object replaceObject(Object obj) {
        return swap.apply(obj);
    }

    static byte[] write(Object root, UnaryOperator<Object> swap) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (Forge out = new Forge(bytes, swap)) {
            out.writeObject(root);
        }
        return bytes.toByteArray();
    }

    static byte[] write(Object root) throws IOException {
        return write(root, o -> o);
    }

    /** The cart's list of lines, wherever the cart keeps it. */
    static boolean isLineList(Object o) {
        return o instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof CartLine;
    }
}
