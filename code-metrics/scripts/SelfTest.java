import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Analiza fixtures/sample-project y compara latest.json con fixtures/expected.json.
 *   java -cp "<skill>/lib/*" <skill>/scripts/SelfTest.java
 * Sale con 1 si alguna expectativa falla.
 */
public final class SelfTest {
    public static void main(String[] args) throws Exception {
        Path skill = CodeMetrics.skillDir();
        Path fixture = skill.resolve("fixtures/sample-project");
        deleteTree(fixture.resolve(".metrics"));
        deleteTree(fixture.resolve("target"));
        CodeMetrics.main(new String[] {"--repo", fixture.toString(), "--coverage"});

        Object report = Json.parse(Files.readString(fixture.resolve(".metrics/latest.json")));
        Map<String, Object> expected = (Map<String, Object>) Json.parse(Files.readString(skill.resolve("fixtures/expected.json")));
        int failed = 0;
        for (Map.Entry<String, Object> e : expected.entrySet()) {
            if (e.getKey().startsWith("_")) continue;
            String key = e.getKey(); Object want = e.getValue();
            String op = key.endsWith(">=") ? ">=" : key.endsWith(">") ? ">" : "==";
            String path = op.equals("==") ? key : key.substring(0, key.length() - op.length());
            Object got = resolve(report, path);
            boolean ok = switch (op) {
                case ">=" -> got instanceof Number g && g.doubleValue() >= ((Number) want).doubleValue();
                case ">" -> got instanceof Number g && g.doubleValue() > ((Number) want).doubleValue();
                default -> Objects.equals(norm(got), norm(want));
            };
            System.out.println((ok ? "OK   " : "FAIL ") + key + " -> " + got + (ok ? "" : " (esperado " + want + ")"));
            if (!ok) failed++;
        }
        deleteTree(fixture.resolve(".metrics"));
        deleteTree(fixture.resolve("target"));
        System.out.println(failed == 0 ? "SELFTEST OK" : "SELFTEST FALLIDO: " + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    private static Object norm(Object o) {
        if (o instanceof Number n) return n.doubleValue();
        if (o instanceof List<?> l) return l.stream().map(SelfTest::norm).toList();
        return o;
    }

    /** Ruta: a.b, arr[0].x, class[fqn].x (busca en classes por fqn), method[id].x (busca en methods por id), x.length */
    private static Object resolve(Object root, String path) {
        Object cur = root;
        for (String seg : path.split("\\.(?![^\\[]*\\])")) {
            if (cur == null) return null;
            if (seg.equals("length")) { cur = cur instanceof List<?> l ? l.size() : null; continue; }
            int b = seg.indexOf('[');
            if (b < 0) { cur = ((Map<?, ?>) cur).get(seg); continue; }
            String name = seg.substring(0, b), sel = seg.substring(b + 1, seg.length() - 1);
            switch (name) {
                case "class" -> cur = find(Json.arr(cur, "classes"), "fqn", sel);
                case "method" -> cur = find(Json.arr(cur, "methods"), "id", sel);
                default -> { List<Object> l = Json.arr(cur, name); int i = Integer.parseInt(sel); cur = i < l.size() ? l.get(i) : null; }
            }
        }
        return cur;
    }

    private static Object find(List<Object> list, String key, String value) {
        for (Object o : list) if (value.equals(Json.str(o, key))) return o;
        return null;
    }

    private static void deleteTree(Path p) throws Exception {
        if (!Files.exists(p)) return;
        try (var s = Files.walk(p)) { s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> { try { Files.delete(x); } catch (Exception e) { throw new RuntimeException(e); } }); }
    }
}
