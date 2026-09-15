import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Escritura pretty y lectura minima de JSON (Map/List/String/Number/Boolean/null). */
final class Json {
    private Json() {}

    static String write(Object o) { StringBuilder sb = new StringBuilder(); write(o, sb, 0); sb.append('\n'); return sb.toString(); }

    @SuppressWarnings("unchecked")
    private static void write(Object o, StringBuilder sb, int indent) {
        if (o == null) { sb.append("null"); return; }
        if (o instanceof String s) { quote(s, sb); return; }
        if (o instanceof Double d) { if (d.isNaN() || d.isInfinite()) sb.append("null"); else sb.append(Math.round(d * 1000) / 1000.0); return; }
        if (o instanceof Float f) { sb.append(Math.round(f * 1000) / 1000.0); return; }
        if (o instanceof Number || o instanceof Boolean) { sb.append(o); return; }
        if (o instanceof Map<?, ?> m) {
            if (m.isEmpty()) { sb.append("{}"); return; }
            sb.append("{\n"); int i = 0;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                pad(sb, indent + 1); quote(String.valueOf(e.getKey()), sb); sb.append(": "); write(e.getValue(), sb, indent + 1);
                sb.append(++i < m.size() ? ",\n" : "\n");
            }
            pad(sb, indent); sb.append('}'); return;
        }
        if (o instanceof List<?> l) {
            if (l.isEmpty()) { sb.append("[]"); return; }
            boolean scalars = l.stream().allMatch(x -> x == null || x instanceof String || x instanceof Number || x instanceof Boolean);
            if (scalars) { sb.append('['); for (int i = 0; i < l.size(); i++) { if (i > 0) sb.append(", "); write(l.get(i), sb, indent); } sb.append(']'); return; }
            sb.append("[\n");
            for (int i = 0; i < l.size(); i++) { pad(sb, indent + 1); write(l.get(i), sb, indent + 1); sb.append(i + 1 < l.size() ? ",\n" : "\n"); }
            pad(sb, indent); sb.append(']'); return;
        }
        quote(String.valueOf(o), sb);
    }

    private static void pad(StringBuilder sb, int n) { for (int i = 0; i < n; i++) sb.append("  "); }

    private static void quote(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\""); case '\\' -> sb.append("\\\\"); case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r"); case '\t' -> sb.append("\\t");
                default -> { if (c < 0x20) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c); }
            }
        }
        sb.append('"');
    }

    static Object parse(String text) { Parser p = new Parser(text); Object v = p.value(); p.ws(); if (p.i != text.length()) throw p.err("contenido tras el valor"); return v; }

    private static final class Parser {
        final String s; int i;
        Parser(String s) { this.s = s; }
        IllegalArgumentException err(String m) { return new IllegalArgumentException("JSON invalido en " + i + ": " + m); }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        Object value() {
            ws(); if (i >= s.length()) throw err("fin inesperado");
            char c = s.charAt(i);
            if (c == '{') return object(); if (c == '[') return array(); if (c == '"') return string();
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (s.startsWith("null", i)) { i += 4; return null; }
            return number();
        }
        Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>(); i++; ws();
            if (s.charAt(i) == '}') { i++; return m; }
            while (true) { ws(); String k = string(); ws(); if (s.charAt(i) != ':') throw err("':' esperado"); i++; m.put(k, value()); ws();
                char c = s.charAt(i++); if (c == '}') return m; if (c != ',') throw err("',' esperado"); }
        }
        List<Object> array() {
            List<Object> l = new ArrayList<>(); i++; ws();
            if (s.charAt(i) == ']') { i++; return l; }
            while (true) { l.add(value()); ws(); char c = s.charAt(i++); if (c == ']') return l; if (c != ',') throw err("',' esperado"); }
        }
        String string() {
            if (s.charAt(i) != '"') throw err("'\"' esperado"); i++;
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\') { char e = s.charAt(i++);
                    switch (e) { case 'n' -> sb.append('\n'); case 't' -> sb.append('\t'); case 'r' -> sb.append('\r'); case 'b' -> sb.append('\b'); case 'f' -> sb.append('\f');
                        case 'u' -> { sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; } default -> sb.append(e); } }
                else sb.append(c);
            }
        }
        Number number() {
            int start = i; while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            String t = s.substring(start, i); if (t.isEmpty()) throw err("valor inesperado");
            if (t.contains(".") || t.contains("e") || t.contains("E")) return Double.parseDouble(t);
            long v = Long.parseLong(t); return v == (int) v ? (Number) (int) v : (Number) v;
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Object o, String key) { Object v = o instanceof Map ? ((Map<String, Object>) o).get(key) : null; return v instanceof Map ? (Map<String, Object>) v : null; }
    @SuppressWarnings("unchecked")
    static List<Object> arr(Object o, String key) { Object v = o instanceof Map ? ((Map<String, Object>) o).get(key) : null; return v instanceof List ? (List<Object>) v : List.of(); }
    static Number num(Object o, String key) { Object v = o instanceof Map ? ((Map<?, ?>) o).get(key) : null; return v instanceof Number n ? n : null; }
    static String str(Object o, String key) { Object v = o instanceof Map ? ((Map<?, ?>) o).get(key) : null; return v == null ? null : String.valueOf(v); }
}
