import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Umbrales -> hallazgos y severidad; clases de datos; puntuacion de hotspots. */
final class Scoring {
    private final Config cfg;

    Scoring(Config cfg) { this.cfg = cfg; }

    static final Map<String, String> ACTIONS = Map.ofEntries(
            Map.entry("cyclo", "Extraer metodos por rama; sustituir cadenas if/else o switch por polimorfismo o mapa de estrategias"),
            Map.entry("cognitive", "Reducir anidamiento y ramas: guard clauses, extraer metodos con nombre de intencion"),
            Map.entry("npath", "Dividir el metodo: cada bloque de decisiones independiente a su propio metodo"),
            Map.entry("method.loc", "Dividir en metodos de una sola responsabilidad"),
            Map.entry("params", "Agrupar parametros en un record/objeto de parametros o usar builder"),
            Map.entry("nesting", "Aplanar con guard clauses y retornos tempranos; extraer el bloque interno"),
            Map.entry("class.loc", "Descomponer por responsabilidad (SRP): extraer colaboradores"),
            Map.entry("wmc", "Clase con demasiada logica: repartir metodos entre clases cohesionadas"),
            Map.entry("fanOut", "Reducir dependencias directas: fachada, agrupar colaboradores o invertir la dependencia"),
            Map.entry("coverage.line", "Anadir tests unitarios empezando por los metodos con mas complejidad no cubierta"),
            Map.entry("coverage.branch", "Cubrir las ramas no ejercitadas (else, casos de switch, excepciones)"),
            Map.entry("dataClass", "Clase de datos: candidata a record o Lombok; sin logica que refactorizar"),
            Map.entry("distance", "Paquete lejos de la secuencia principal: revisar abstraccion/estabilidad (zona de dolor o de inutilidad)"),
            Map.entry("cycle", "Romper el ciclo: mover las clases compartidas a un paquete comun o invertir la dependencia con una interfaz"),
            Map.entry("duplication", "Extraer el bloque duplicado a un metodo o clase compartida"));

    // ---- metodos ----
    List<Model.Finding> methodFindings(Model.MethodMetrics m) {
        List<Model.Finding> f = new ArrayList<>();
        check(f, "cyclo", m.cyclo(), "method.cyclo", "cyclo");
        check(f, "cognitive", m.cognitive(), "method.cognitive", "cognitive");
        check(f, "npath", m.npath(), "method.npath", "npath");
        check(f, "loc", m.loc(), "method.loc", "method.loc");
        check(f, "params", m.params(), "method.params", "params");
        check(f, "nesting", m.nesting(), "method.nesting", "nesting");
        return f;
    }

    // ---- clases ----
    void scoreClass(Model.ClassMetrics c) {
        c.dataClass = isDataClass(c);
        List<Model.Finding> f = c.findings;
        if (c.dataClass) {
            f.add(new Model.Finding("dataClass", c.noam, null, "ok", ACTIONS.get("dataClass")));
        } else {
            check(f, "loc", c.loc, "class.loc", "class.loc");
            check(f, "wmc", c.wmc, "class.wmc", "wmc");
            if (c.coverage != null && c.wmc >= cfg.i("coverage.class.minWmc")) {
                checkLow(f, "coverage.line", pct(c.coverage.line()), "coverage.line");
                if (c.coverage.branchesCovered() + c.coverage.branchesMissed() > 0) checkLow(f, "coverage.branch", pct(c.coverage.branch()), "coverage.branch");
            }
        }
        check(f, "fanOut", c.fanOut, "class.fanOut", "fanOut");
        String sev = "ok";
        for (Model.Finding x : f) sev = Model.worst(sev, x.severity());
        for (Model.MethodMetrics m : c.methods) for (Model.Finding x : methodFindings(m)) sev = Model.worst(sev, x.severity());
        c.severity = sev;
        c.hotspotScore = c.dataClass ? 0 : hotspotScore(c);
    }

    boolean isDataClass(Model.ClassMetrics c) {
        if (c.methodsCount == 0 || c.kind.equals("interface") || c.kind.equals("annotation")) return false;
        double noamRatio = (double) c.noam / c.methodsCount;
        return noamRatio >= cfg.d("dataClass.noamRatio") && c.woc >= 0 && c.woc <= cfg.d("dataClass.woc");
    }

    /** missedComplexity x (1 + log2(1 + churn)); sin cobertura: wmc x (1 + log2(1 + churn)). */
    double hotspotScore(Model.ClassMetrics c) {
        double base = c.coverage != null ? c.coverage.complexityMissed() : c.wmc;
        double churnFactor = 1 + Math.log(1 + Math.max(0, c.churn)) / Math.log(2);
        return Math.round(base * churnFactor * 100) / 100.0;
    }

    List<Model.Hotspot> hotspots(List<Model.ClassMetrics> classes) {
        List<Model.ClassMetrics> sorted = new ArrayList<>(classes);
        sorted.removeIf(c -> c.dataClass || c.hotspotScore <= 0);
        sorted.sort(Comparator.comparingDouble((Model.ClassMetrics c) -> c.hotspotScore).reversed());
        List<Model.Hotspot> out = new ArrayList<>();
        int limit = cfg.i("hotspots.limit");
        for (int i = 0; i < sorted.size() && i < limit; i++) {
            Model.ClassMetrics c = sorted.get(i);
            List<String> reasons = new ArrayList<>();
            if (c.coverage != null) reasons.add("complejidad no cubierta " + c.coverage.complexityMissed() + " de " + (c.coverage.complexityMissed() + c.coverage.complexityCovered()));
            else reasons.add("wmc " + c.wmc + " (sin datos de cobertura)");
            if (c.churn > 0) reasons.add("churn " + c.churn + " commits");
            String action = null;
            for (Model.Finding f : c.findings) if (!f.severity().equals("ok")) { reasons.add(f.metric() + " " + f.value() + " (" + f.severity() + ")"); if (action == null) action = f.suggestedAction(); }
            Model.MethodMetrics worst = c.methods.stream().max(Comparator.comparingInt(Model.MethodMetrics::cyclo)).orElse(null);
            if (worst != null && worst.cyclo() >= cfg.i("method.cyclo.warn")) { reasons.add("metodo " + worst.signature() + " cyclo " + worst.cyclo()); if (action == null) action = ACTIONS.get("cyclo"); }
            if (action == null) action = c.coverage != null ? ACTIONS.get("coverage.line") : ACTIONS.get("wmc");
            out.add(new Model.Hotspot(i + 1, c.fqn, c.hotspotScore, c.coverage == null ? null : c.coverage.complexityMissed(), c.wmc,
                    c.coverage == null ? null : pct(c.coverage.line()), c.churn, reasons, action));
        }
        return out;
    }

    // ---- paquetes ----
    void scorePackage(Model.PackageMetrics p) {
        if (p.types >= cfg.i("package.minTypes")) checkD(p.findings, "distance", p.distance, "package.distance", "distance");
        String sev = "ok";
        for (Model.Finding x : p.findings) sev = Model.worst(sev, x.severity());
        p.severity = sev;
    }

    String duplicationSeverity(Model.Duplication d) {
        if (d == null) return "ok";
        if (d.ratio() >= cfg.d("duplication.ratio.critical")) return "critical";
        if (d.ratio() >= cfg.d("duplication.ratio.warn")) return "warn";
        return "ok";
    }

    static String coverageSeverity(Config cfg, double linePct) {
        if (linePct < cfg.d("coverage.line.critical")) return "critical";
        if (linePct < cfg.d("coverage.line.warn")) return "warn";
        return "ok";
    }

    // ---- helpers ----
    static double pct(double ratio) { return Math.round(ratio * 1000) / 10.0; }

    private void check(List<Model.Finding> f, String metric, long value, String key, String action) {
        if (value < 0) return;
        long warn = cfg.i(key + ".warn"), crit = cfg.i(key + ".critical");
        if (value >= crit) f.add(new Model.Finding(metric, value, crit, "critical", ACTIONS.get(action)));
        else if (value >= warn) f.add(new Model.Finding(metric, value, warn, "warn", ACTIONS.get(action)));
    }

    private void checkD(List<Model.Finding> f, String metric, double value, String key, String action) {
        double warn = cfg.d(key + ".warn"), crit = cfg.d(key + ".critical");
        if (value > crit) f.add(new Model.Finding(metric, value, crit, "critical", ACTIONS.get(action)));
        else if (value > warn) f.add(new Model.Finding(metric, value, warn, "warn", ACTIONS.get(action)));
    }

    private void checkLow(List<Model.Finding> f, String metric, double value, String key) {
        double warn = cfg.d(key + ".warn"), crit = cfg.d(key + ".critical");
        if (value < crit) f.add(new Model.Finding(metric, value, crit, "critical", ACTIONS.get(key)));
        else if (value < warn) f.add(new Model.Finding(metric, value, warn, "warn", ACTIONS.get(key)));
    }
}
