import java.util.ArrayList;
import java.util.List;
import visual.VisualDeserialization;

public class Playground {
    public static void main(String[] args) {
        VisualDeserialization lab = VisualDeserialization.lab();

        // Even with only harmless classes allowed, bytes can still make the
        // server burn memory and CPU: a huge array length, or a graph nested so
        // deep that reading it overflows the stack. A filter carries limits too,
        // and the array length is checked before the array is allocated.
        lab.useFilter("maxarray=1000;maxdepth=10;java.util.ArrayList;java.lang.Object;!*");

        // 5000 bytes where at most 1000 are allowed.
        lab.readAs(lab.serialize(new byte[5000]), byte[].class);

        // A list nested 30 levels deep where at most 10 are allowed.
        List<Object> deep = new ArrayList<>();
        List<Object> cursor = deep;
        for (int i = 0; i < 30; i++) {
            List<Object> inner = new ArrayList<>();
            cursor.add(inner);
            cursor = inner;
        }
        lab.readAs(lab.serialize(deep), List.class);

        // A shallow list of the same classes passes.
        List<Object> shallow = new ArrayList<>();
        shallow.add(new ArrayList<>());
        lab.readAs(lab.serialize(shallow), List.class);

        lab.report();
    }
}
