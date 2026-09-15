import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Umbrales y opciones: defaults + override desde .metrics/config.properties. */
final class Config {
    final Properties props = new Properties();

    static final Map<String, String> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put("method.cyclo.warn", "10");      DEFAULTS.put("method.cyclo.critical", "20");
        DEFAULTS.put("method.cognitive.warn", "15");  DEFAULTS.put("method.cognitive.critical", "25");
        DEFAULTS.put("method.npath.warn", "200");     DEFAULTS.put("method.npath.critical", "1000");
        DEFAULTS.put("method.loc.warn", "50");        DEFAULTS.put("method.loc.critical", "100");
        DEFAULTS.put("method.params.warn", "5");      DEFAULTS.put("method.params.critical", "7");
        DEFAULTS.put("method.nesting.warn", "3");     DEFAULTS.put("method.nesting.critical", "5");
        DEFAULTS.put("class.loc.warn", "500");        DEFAULTS.put("class.loc.critical", "1000");
        DEFAULTS.put("class.wmc.warn", "50");         DEFAULTS.put("class.wmc.critical", "100");
        DEFAULTS.put("class.fanOut.warn", "20");      DEFAULTS.put("class.fanOut.critical", "30");
        DEFAULTS.put("coverage.line.warn", "80");     DEFAULTS.put("coverage.line.critical", "60");
        DEFAULTS.put("coverage.branch.warn", "70");   DEFAULTS.put("coverage.branch.critical", "50");
        DEFAULTS.put("coverage.class.minWmc", "10");
        DEFAULTS.put("package.distance.warn", "0.5"); DEFAULTS.put("package.distance.critical", "0.7");
        DEFAULTS.put("package.minTypes", "5");
        DEFAULTS.put("duplication.ratio.warn", "3");  DEFAULTS.put("duplication.ratio.critical", "8");
        DEFAULTS.put("dataClass.woc", "0.2");         DEFAULTS.put("dataClass.noamRatio", "0.8");
        DEFAULTS.put("churn.days", "90");
        DEFAULTS.put("cpd.minimumTokens", "80");
        DEFAULTS.put("hotspots.limit", "20");
        DEFAULTS.put("history.keep", "30");
        DEFAULTS.put("includeTests", "false");
        DEFAULTS.put("exclude", "");
        DEFAULTS.put("diff.base", "origin/develop,develop,master,main");
    }

    Config(Path repoRoot, Path versions) {
        props.putAll(DEFAULTS);
        load(versions);
        load(repoRoot.resolve(".metrics/config.properties"));
    }

    private void load(Path p) {
        if (p == null || !Files.isRegularFile(p)) return;
        try (InputStream in = Files.newInputStream(p)) { props.load(in); } catch (IOException e) { throw new IllegalStateException("No se puede leer " + p, e); }
    }

    int i(String key) { return Integer.parseInt(props.getProperty(key).trim()); }
    double d(String key) { return Double.parseDouble(props.getProperty(key).trim()); }
    boolean b(String key) { return Boolean.parseBoolean(props.getProperty(key).trim()); }
    String s(String key) { return props.getProperty(key, "").trim(); }
    List<String> list(String key) { String v = s(key); return v.isEmpty() ? List.of() : List.of(v.split("\\s*,\\s*")); }

    /** Umbrales efectivos (solo claves de umbral) para el bloque `thresholds` del JSON. */
    Map<String, Object> effectiveThresholds() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : DEFAULTS.keySet()) {
            if (k.endsWith(".warn") || k.endsWith(".critical") || k.startsWith("dataClass.") || k.equals("coverage.class.minWmc") || k.equals("package.minTypes") || k.equals("cpd.minimumTokens") || k.equals("churn.days")) {
                String v = props.getProperty(k).trim();
                m.put(k, v.matches("-?\\d+") ? Integer.valueOf(v) : v.matches("-?\\d*\\.\\d+") ? Double.valueOf(v) : v);
            }
        }
        return m;
    }
}
