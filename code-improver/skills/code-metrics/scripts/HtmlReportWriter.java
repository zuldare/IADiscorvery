import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** REPORT.html autocontenido: estado de cada metrica (cumple / aviso / incumple), hotspots, detalle y glosario. */
final class HtmlReportWriter {
    private HtmlReportWriter() {}

    record Glossary(String key, String name, String level, String meaning, String why, String how, String thresholdKey, String direction) {}

    static final List<Glossary> GLOSSARY = List.of(
        new Glossary("cyclo", "Complejidad ciclomatica", "metodo", "Numero de caminos independientes por el codigo: 1 + cada if, for, while, case, catch, &&, ||, ?:.", "Cada camino es un caso de prueba necesario; por encima de 10 el metodo ya no cabe en la cabeza y los tests no lo cubren.", "PMD CYCLO sobre el AST del metodo.", "method.cyclo", "high"),
        new Glossary("cognitive", "Complejidad cognitiva", "metodo", "Cuanto cuesta leer el metodo: penaliza anidamiento y saltos de flujo, no cuenta la sintaxis que el lector procesa de un vistazo.", "Predice mejor que la ciclomatica el tiempo de comprension y los errores al modificar.", "PMD COGNITIVE_COMPLEXITY (regla de SonarSource).", "method.cognitive", "high"),
        new Glossary("npath", "NPath", "metodo", "Numero de rutas de ejecucion acumuladas (producto de las ramas, no suma).", "Crece exponencialmente con las decisiones secuenciales; indica metodos imposibles de probar exhaustivamente.", "PMD NPATH_COMP.", "method.npath", "high"),
        new Glossary("method.loc", "Lineas por metodo", "metodo", "Lineas fisicas del metodo, incluidas llaves y comentarios.", "Un metodo largo esconde varias responsabilidades y dificulta la extraccion.", "PMD LINES_OF_CODE.", "method.loc", "high"),
        new Glossary("params", "Parametros", "metodo", "Numero de parametros formales.", "Mas de 4-5 parametros suele indicar un objeto de parametros ausente o un metodo que hace demasiado.", "Aridad del AST.", "method.params", "high"),
        new Glossary("nesting", "Anidamiento", "metodo", "Profundidad maxima de estructuras de control (if/for/while/switch/try). Un else-if no suma nivel.", "Cada nivel multiplica el estado mental que hay que mantener; guard clauses y extraccion lo aplanan.", "Calculo propio sobre el AST de PMD.", "method.nesting", "high"),
        new Glossary("wmc", "WMC (Weighted Method Count)", "clase", "Suma de la complejidad ciclomatica de todos los metodos de la clase.", "Mide cuanta logica concentra una clase; alto WMC con muchos metodos es una God Class.", "PMD WEIGHED_METHOD_COUNT. No se aplica umbral a clases de datos.", "class.wmc", "high"),
        new Glossary("class.loc", "Lineas por clase", "clase", "Lineas fisicas de la clase.", "Clases largas mezclan responsabilidades y generan conflictos de merge.", "PMD LINES_OF_CODE.", "class.loc", "high"),
        new Glossary("fanOut", "Fan-out (aprox. CBO)", "clase", "Tipos distintos que la clase referencia, incluidos externos (Spring, SDKs).", "Acoplamiento eferente: cuantas cosas pueden romper esta clase al cambiar. Las @Configuration lo disparan por diseno.", "PMD FAN_OUT.", "class.fanOut", "high"),
        new Glossary("tcc", "TCC (Tight Class Cohesion)", "clase", "Fraccion de pares de metodos que comparten al menos un atributo de instancia (0..1).", "Cohesion baja = la clase agrupa metodos que no tienen que ver entre si; candidata a dividir.", "PMD TIGHT_CLASS_COHESION. Informativo.", null, "low"),
        new Glossary("woc", "WOC (Weight of Class)", "clase", "Fraccion de metodos publicos que no son accesores (0..1).", "Cerca de 0 = clase de datos (solo getters/setters).", "PMD WEIGHT_OF_CLASS. Se usa para marcar dataClass.", null, "low"),
        new Glossary("atfd", "ATFD (Access to Foreign Data)", "clase", "Accesos a atributos o accesores de otras clases.", "Alto ATFD con bajo TCC = envidia de features: la logica deberia vivir en la otra clase.", "PMD ACCESS_TO_FOREIGN_DATA. Informativo.", null, "high"),
        new Glossary("dit", "DIT (Depth of Inheritance Tree)", "clase", "Niveles de herencia hasta Object.", "Jerarquias profundas hacen impredecible el comportamiento heredado.", "Tipos resueltos por PMD; necesita el classpath auxiliar para superclases externas. Informativo.", null, "high"),
        new Glossary("rfc", "RFC (Response for Class)", "clase", "Metodos propios mas metodos distintos que invoca.", "Cuantas cosas pueden ejecutarse al llamar a la clase: superficie de prueba.", "Calculo propio. Informativo.", null, "high"),
        new Glossary("churn", "Churn", "clase", "Commits que han tocado el fichero en la ventana configurada (90 dias anclados al ultimo commit).", "Codigo complejo que ademas cambia mucho es donde aparecen los bugs; multiplica el score de hotspot.", "git log.", null, "high"),
        new Glossary("coverage.line", "Cobertura de lineas", "clase / proyecto", "Porcentaje de lineas ejecutadas por los tests.", "Sin cobertura, cualquier refactor es a ciegas.", "JaCoCo (surefire; failsafe con --with-it). Umbral por clase solo si WMC >= coverage.class.minWmc.", "coverage.line", "low"),
        new Glossary("coverage.branch", "Cobertura de ramas", "clase / proyecto", "Porcentaje de ramas de decision (if/else, case) ejecutadas.", "Mas exigente que lineas: detecta else y casos de error nunca probados.", "JaCoCo.", "coverage.branch", "low"),
        new Glossary("missedComplexity", "Complejidad no cubierta", "clase", "Ramas ciclomaticas que ningun test ejecuta.", "Es la base del score de hotspot: complejidad real sin red de seguridad.", "Contador COMPLEXITY missed de JaCoCo.", null, "high"),
        new Glossary("distance", "Distancia a la secuencia principal (D)", "paquete", "|A + I - 1| con A = abstraccion (tipos abstractos/total) e I = inestabilidad (Ce/(Ca+Ce)).", "D alta = paquete concreto y muy usado (zona de dolor, rigido) o abstracto y sin usar (zona de inutilidad).", "Grafo de imports entre paquetes del proyecto. Solo paquetes con >= package.minTypes tipos.", "package.distance", "high"),
        new Glossary("cycle", "Ciclos de paquetes", "paquete", "Grupos de paquetes que se importan mutuamente.", "Impiden aislar, testear y extraer modulos; cualquier cambio se propaga al ciclo entero.", "Componentes fuertemente conexas (Tarjan). Siempre critical.", null, "high"),
        new Glossary("duplication", "Duplicacion", "proyecto", "Porcentaje de lineas que son copia de otro bloque de >= N tokens.", "Cada copia es un bug por arreglar dos veces.", "CPD, ignorando anotaciones.", "duplication.ratio", "high"),
        new Glossary("dataClass", "Clase de datos", "clase", "Clase cuyos metodos son casi todos accesores y sin logica (WOC bajo).", "No es un defecto: se excluye de hotspots y de umbrales de WMC/LOC para no perseguir getters.", "noam/metodos >= dataClass.noamRatio y woc <= dataClass.woc.", null, "high"),
        new Glossary("hotspotScore", "Score de hotspot", "clase", "missedComplexity x (1 + log2(1 + churn)); sin cobertura, WMC en lugar de missedComplexity.", "Ordena por donde empezar: complejidad sin tests que ademas se toca a menudo.", "Calculo propio. Las clases de datos no puntuan.", null, "high")
    );

    record Row(String metric, String level, String scope, String worst, int warnCount, int critCount, String status) {}

    static String write(Map<String, Object> report, List<Model.ClassMetrics> classes, List<Model.PackageMetrics> packages,
                        List<Model.Cycle> cycles, List<Model.Hotspot> hotspots, Model.Duplication dup, Config cfg) {
        Scoring scoring = new Scoring(cfg);
        Map<String, Object> meta = Json.obj(report, "meta"), summary = Json.obj(report, "summary"), tests = Json.obj(report, "tests");
        Map<String, Object> cov = Json.obj(summary, "coverage");
        Map<String, Object> prev = Json.obj(Json.obj(report, "delta"), "previous");
        boolean comparable = prev != null && Boolean.TRUE.equals(prev.get("comparable"));
        StringBuilder h = new StringBuilder(64 * 1024);

        h.append("<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">");
        h.append("<title>Code metrics: ").append(esc(Json.str(meta, "repo"))).append("</title><style>").append(CSS).append("</style></head><body>");
        h.append("<header><h1>Code metrics <span class=\"repo\">").append(esc(Json.str(meta, "repo"))).append("</span></h1><p class=\"meta\">");
        h.append("commit <code>").append(esc(Json.str(meta, "sha"))).append("</code> · rama <code>").append(esc(String.valueOf(Json.str(meta, "branch")))).append("</code> · modo <code>").append(esc(Json.str(meta, "mode")));
        if (Json.str(meta, "package") != null) h.append(' ').append(esc(Json.str(meta, "package")));
        if (Json.str(meta, "base") != null) h.append(" vs ").append(esc(Json.str(meta, "base")));
        h.append("</code> · ").append(esc(Json.str(meta, "timestamp"))).append(" · cobertura: ").append(esc(Json.str(meta, "coverageSource"))).append(" · PMD ").append(esc(Json.str(Json.obj(meta, "tools"), "pmd"))).append("</p></header><main>");

        // ---- tiles ----
        int critical = Json.num(summary, "critical").intValue(), warn = Json.num(summary, "warn").intValue();
        h.append("<section class=\"tiles\">");
        tile(h, "Hallazgos critical", String.valueOf(critical), deltaTxt(prev, comparable, "critical", critical, false), critical == 0 ? "good" : "critical");
        tile(h, "Hallazgos warn", String.valueOf(warn), deltaTxt(prev, comparable, "warn", warn, false), warn == 0 ? "good" : "warning");
        if (cov != null) {
            double line = Json.num(cov, "line").doubleValue();
            tile(h, "Cobertura de lineas", fmt(line) + "%", deltaTxt(prev, comparable, "coverageLine", line, true), status(Scoring.coverageSeverity(cfg, line)));
            Number br = Json.num(cov, "branch");
            tile(h, "Cobertura de ramas", br == null ? "n/a" : fmt(br.doubleValue()) + "%", null, br == null ? "neutral" : status(br.doubleValue() < cfg.d("coverage.branch.critical") ? "critical" : br.doubleValue() < cfg.d("coverage.branch.warn") ? "warn" : "ok"));
        } else {
            tile(h, "Cobertura", "no disponible", esc(String.valueOf(Json.str(summary, "coverageUnavailableReason"))), "neutral");
        }
        String dupSev = scoring.duplicationSeverity(dup);
        tile(h, "Duplicacion", dup == null ? "n/a" : fmt(dup.ratio()) + "%", dup == null ? null : dup.blocks().size() + " bloques", dup == null ? "neutral" : status(dupSev));
        tile(h, "Ciclos de paquetes", String.valueOf(cycles.size()), null, cycles.isEmpty() ? "good" : "critical");
        tile(h, "Clases · metodos", Json.num(summary, "classes") + " · " + Json.num(summary, "methods"), Json.num(summary, "dataClasses") + " clases de datos", "neutral");
        if (tests != null) { int fail = Json.num(tests, "failures").intValue() + Json.num(tests, "errors").intValue(); tile(h, "Tests ejecutados", String.valueOf(Json.num(tests, "run")), fail + " fallidos · " + Json.num(tests, "skipped") + " omitidos", fail == 0 ? "good" : "critical"); }
        h.append("</section>");
        if (prev != null && !comparable) h.append("<p class=\"note\">Los deltas se omiten: el snapshot anterior (modo ").append(esc(Json.str(prev, "mode"))).append(") no es comparable con esta ejecucion.</p>");
        List<Object> warnings = Json.arr(meta, "warnings");
        if (!warnings.isEmpty()) { h.append("<section class=\"warnings\"><h2>Avisos</h2><ul>"); for (Object w : warnings) h.append("<li>").append(esc(String.valueOf(w))).append("</li>"); h.append("</ul></section>"); }

        // ---- cumplimiento ----
        h.append("<section><h2>Cumplimiento por metrica</h2><p class=\"lead\">Estado de cada umbral en el ambito analizado. <b>Cumple</b>: ningun elemento supera el umbral de aviso. <b>Aviso</b>: hay elementos entre aviso y critico. <b>Incumple</b>: hay elementos en critico. Pulsa el nombre para ver la definicion.</p>");
        h.append("<table class=\"sortable\"><thead><tr><th>Metrica</th><th>Nivel</th><th class=\"num\">Umbral aviso</th><th class=\"num\">Umbral critico</th><th class=\"num\">Peor valor</th><th class=\"num\">En aviso</th><th class=\"num\">En critico</th><th>Estado</th></tr></thead><tbody>");
        for (Row r : complianceRows(classes, packages, cycles, dup, cov, cfg, scoring)) {
            Glossary g = glossary(r.metric());
            h.append("<tr><td><a href=\"#g-").append(esc(r.metric())).append("\">").append(esc(g == null ? r.metric() : g.name())).append("</a></td><td>").append(esc(r.level())).append("</td>");
            String tk = g == null ? null : g.thresholdKey();
            h.append("<td class=\"num\">").append(tk == null ? "-" : esc(thr(cfg, tk + ".warn", g.direction()))).append("</td><td class=\"num\">").append(tk == null ? "-" : esc(thr(cfg, tk + ".critical", g.direction()))).append("</td>");
            h.append("<td class=\"num\">").append(esc(r.worst())).append("</td><td class=\"num\">").append(r.warnCount()).append("</td><td class=\"num\">").append(r.critCount()).append("</td><td>").append(badge(status(r.status()))).append("</td></tr>");
        }
        h.append("</tbody></table></section>");

        // ---- hotspots ----
        h.append("<section><h2>Hotspots: por donde empezar</h2><p class=\"lead\">Ordenados por score = complejidad no cubierta x (1 + log2(1 + churn)). Las clases de datos no puntuan.</p>");
        if (hotspots.isEmpty()) h.append("<p>Sin hotspots.</p>");
        else {
            double max = hotspots.get(0).score();
            h.append("<table><thead><tr><th class=\"num\">#</th><th>Clase</th><th>Score</th><th class=\"num\">Compl. no cubierta</th><th class=\"num\">WMC</th><th class=\"num\">Cob. lineas</th><th class=\"num\">Churn</th><th>Motivos</th><th>Accion sugerida</th></tr></thead><tbody>");
            for (Model.Hotspot hs : hotspots) {
                h.append("<tr><td class=\"num\">").append(hs.rank()).append("</td><td><code>").append(esc(hs.classFqn())).append("</code></td>");
                h.append("<td class=\"meter\"><span class=\"track\"><span class=\"fill\" style=\"width:").append(fmt(100 * hs.score() / Math.max(max, 1e-9))).append("%\"></span></span><span class=\"val\">").append(fmt(hs.score())).append("</span></td>");
                h.append("<td class=\"num\">").append(hs.missedComplexity() == null ? "-" : hs.missedComplexity()).append("</td><td class=\"num\">").append(hs.wmc()).append("</td><td class=\"num\">").append(hs.lineCoverage() == null ? "-" : fmt(hs.lineCoverage()) + "%").append("</td><td class=\"num\">").append(hs.churn()).append("</td>");
                h.append("<td class=\"small\">").append(esc(String.join(" · ", hs.reasons()))).append("</td><td class=\"small\">").append(esc(hs.suggestedAction())).append("</td></tr>");
            }
            h.append("</tbody></table>");
        }
        h.append("</section>");

        // ---- clases ----
        List<Model.ClassMetrics> flagged = classes.stream().filter(c -> !c.severity.equals("ok")).sorted(Comparator.comparingInt((Model.ClassMetrics c) -> -Model.sev(c.severity)).thenComparing(c -> -c.hotspotScore)).toList();
        h.append("<section><h2>Clases con hallazgos <span class=\"count\">").append(flagged.size()).append(" de ").append(classes.size()).append("</span></h2>");
        if (flagged.isEmpty()) h.append("<p>Ninguna clase supera umbrales.</p>");
        else {
            h.append("<table class=\"sortable\"><thead><tr><th>Clase</th><th>Estado</th><th class=\"num\">WMC</th><th class=\"num\">LOC</th><th class=\"num\">Fan-out</th><th class=\"num\">TCC</th><th class=\"num\">Cob. lineas</th><th class=\"num\">Churn</th><th>Hallazgos</th></tr></thead><tbody>");
            for (Model.ClassMetrics c : flagged) {
                h.append("<tr><td><code>").append(esc(c.fqn)).append("</code>").append(c.dataClass ? " <span class=\"tag\">data</span>" : "").append("</td><td>").append(badge(status(c.severity))).append("</td>");
                h.append("<td class=\"num\">").append(c.wmc).append("</td><td class=\"num\">").append(c.loc).append("</td><td class=\"num\">").append(c.fanOut).append("</td><td class=\"num\">").append(c.tcc < 0 ? "-" : fmt(c.tcc)).append("</td>");
                h.append("<td class=\"num\">").append(c.coverage == null ? "-" : fmt(Scoring.pct(c.coverage.line())) + "%").append("</td><td class=\"num\">").append(c.churn).append("</td><td class=\"small\">");
                List<String> fs = new ArrayList<>();
                for (Model.Finding f : c.findings) if (!f.severity().equals("ok")) fs.add(f.metric() + " " + f.value() + " (" + f.severity() + ")");
                for (Model.MethodMetrics m : c.methods) for (Model.Finding f : scoring.methodFindings(m)) fs.add(m.signature() + ": " + f.metric() + " " + f.value() + " (" + f.severity() + ")");
                h.append(esc(String.join(" · ", fs))).append("</td></tr>");
            }
            h.append("</tbody></table>");
        }
        h.append("</section>");

        // ---- metodos ----
        List<Model.MethodMetrics> methods = classes.stream().flatMap(c -> c.methods.stream()).filter(m -> !scoring.methodFindings(m).isEmpty()).sorted(Comparator.comparingInt(Model.MethodMetrics::cyclo).reversed()).toList();
        h.append("<section><h2>Metodos por encima de umbral <span class=\"count\">").append(methods.size()).append("</span></h2>");
        if (methods.isEmpty()) h.append("<p>Ninguno.</p>");
        else {
            h.append("<table class=\"sortable\"><thead><tr><th>Metodo</th><th class=\"num\">Linea</th><th class=\"num\">Cyclo</th><th class=\"num\">Cognitiva</th><th class=\"num\">NPath</th><th class=\"num\">LOC</th><th class=\"num\">Params</th><th class=\"num\">Anidamiento</th><th>Estado</th></tr></thead><tbody>");
            for (Model.MethodMetrics m : methods) {
                String sev = "ok"; for (Model.Finding f : scoring.methodFindings(m)) sev = Model.worst(sev, f.severity());
                h.append("<tr><td><code>").append(esc(m.classFqn())).append('.').append(esc(m.signature())).append("</code></td><td class=\"num\">").append(m.line()).append("</td>");
                h.append(cell(m.cyclo(), cfg, "method.cyclo")).append(cell(m.cognitive(), cfg, "method.cognitive")).append(cell(m.npath(), cfg, "method.npath")).append(cell(m.loc(), cfg, "method.loc")).append(cell(m.params(), cfg, "method.params")).append(cell(m.nesting(), cfg, "method.nesting"));
                h.append("<td>").append(badge(status(sev))).append("</td></tr>");
            }
            h.append("</tbody></table>");
        }
        h.append("</section>");

        // ---- paquetes ----
        h.append("<section><h2>Paquetes</h2>");
        if (!cycles.isEmpty()) { h.append("<h3>Ciclos</h3><ul class=\"cycles\">"); for (Model.Cycle c : cycles) h.append("<li>").append(badge("critical")).append(" <code>").append(esc(String.join("</code> ⇄ <code>", c.packages().stream().map(HtmlReportWriter::esc).toList()))).append("</code></li>"); h.append("</ul>"); }
        h.append("<table class=\"sortable\"><thead><tr><th>Paquete</th><th class=\"num\">Tipos</th><th class=\"num\">Ca</th><th class=\"num\">Ce</th><th class=\"num\">I</th><th class=\"num\">A</th><th class=\"num\">D</th><th class=\"num\">Cob. lineas</th><th>Estado</th></tr></thead><tbody>");
        for (Model.PackageMetrics p : packages.stream().sorted(Comparator.comparingDouble((Model.PackageMetrics x) -> -x.distance)).toList()) {
            h.append("<tr><td><code>").append(esc(p.name)).append("</code></td><td class=\"num\">").append(p.types).append("</td><td class=\"num\">").append(p.ca).append("</td><td class=\"num\">").append(p.ce).append("</td>");
            h.append("<td class=\"num\">").append(fmt(p.instability)).append("</td><td class=\"num\">").append(fmt(p.abstractness)).append("</td><td class=\"num\">").append(fmt(p.distance)).append("</td>");
            h.append("<td class=\"num\">").append(p.coverage == null ? "-" : fmt(Scoring.pct(p.coverage.line())) + "%").append("</td><td>").append(badge(status(p.severity))).append("</td></tr>");
        }
        h.append("</tbody></table></section>");

        // ---- duplicacion ----
        h.append("<section><h2>Duplicacion</h2>");
        if (dup == null) h.append("<p>No disponible.</p>");
        else if (dup.blocks().isEmpty()) h.append("<p>Sin bloques duplicados de al menos ").append(dup.minimumTokens()).append(" tokens.</p>");
        else {
            h.append("<p class=\"lead\">").append(fmt(dup.ratio())).append("% (").append(dup.duplicatedLines()).append(" de ").append(dup.totalLines()).append(" lineas). Bloques de al menos ").append(dup.minimumTokens()).append(" tokens:</p><table><thead><tr><th class=\"num\">Lineas</th><th class=\"num\">Tokens</th><th>Apariciones</th></tr></thead><tbody>");
            int n = 0;
            for (Model.DupBlock b : dup.blocks()) {
                if (++n > 50) break;
                h.append("<tr><td class=\"num\">").append(b.lines()).append("</td><td class=\"num\">").append(b.tokens()).append("</td><td class=\"small\">");
                List<String> occ = new ArrayList<>(); for (Model.DupOccurrence o : b.occurrences()) occ.add("<code>" + esc(o.file()) + ":" + o.line() + "</code>");
                h.append(String.join(" · ", occ)).append("</td></tr>");
            }
            h.append("</tbody></table>");
        }
        h.append("</section>");

        // ---- glosario ----
        h.append("<section><h2>Glosario de metricas</h2><p class=\"lead\">Que mide cada metrica, por que importa y como se calcula. Los umbrales son los efectivos de esta ejecucion (defaults o <code>.metrics/config.properties</code>).</p><dl class=\"glossary\">");
        for (Glossary g : GLOSSARY) {
            h.append("<dt id=\"g-").append(esc(g.key())).append("\">").append(esc(g.name())).append(" <span class=\"tag\">").append(esc(g.level())).append("</span>");
            if (g.thresholdKey() != null) h.append(" <span class=\"thr\">aviso ").append(esc(thr(cfg, g.thresholdKey() + ".warn", g.direction()))).append(" · critico ").append(esc(thr(cfg, g.thresholdKey() + ".critical", g.direction()))).append("</span>");
            h.append("</dt><dd><p><b>Que mide.</b> ").append(esc(g.meaning())).append("</p><p><b>Por que importa.</b> ").append(esc(g.why())).append("</p><p><b>Como se calcula.</b> ").append(esc(g.how())).append("</p></dd>");
        }
        h.append("</dl></section></main><footer>Generado por la skill code-metrics. Los numeros son deterministas (PMD, CPD, JaCoCo, git); las acciones sugeridas son plantillas por regla.</footer>");
        h.append("<script>").append(JS).append("</script></body></html>");
        return h.toString();
    }

    // ---- filas de cumplimiento ----
    static List<Row> complianceRows(List<Model.ClassMetrics> classes, List<Model.PackageMetrics> packages, List<Model.Cycle> cycles, Model.Duplication dup, Map<String, Object> cov, Config cfg, Scoring scoring) {
        List<Row> rows = new ArrayList<>();
        List<Model.MethodMetrics> methods = classes.stream().flatMap(c -> c.methods.stream()).toList();
        rows.add(methodRow("cyclo", methods, cfg, m -> m.cyclo()));
        rows.add(methodRow("cognitive", methods, cfg, m -> m.cognitive()));
        rows.add(methodRow("npath", methods, cfg, m -> m.npath()));
        rows.add(methodRow("method.loc", methods, cfg, m -> m.loc()));
        rows.add(methodRow("params", methods, cfg, m -> m.params()));
        rows.add(methodRow("nesting", methods, cfg, m -> m.nesting()));
        List<Model.ClassMetrics> logic = classes.stream().filter(c -> !c.dataClass).toList();
        rows.add(classRow("wmc", "class.wmc", logic, cfg, c -> c.wmc, "clases (sin data)"));
        rows.add(classRow("class.loc", "class.loc", logic, cfg, c -> c.loc, "clases (sin data)"));
        rows.add(classRow("fanOut", "class.fanOut", classes, cfg, c -> c.fanOut, "clases"));
        if (cov != null) {
            int w = 0, k = 0; double worst = 100;
            for (Model.ClassMetrics c : classes) for (Model.Finding f : c.findings) if (f.metric().equals("coverage.line")) { if (f.severity().equals("critical")) k++; else w++; worst = Math.min(worst, f.value().doubleValue()); }
            double project = Json.num(cov, "line").doubleValue();
            rows.add(new Row("coverage.line", "clase / proyecto", "", "proyecto " + fmt(project) + "%" + (k + w > 0 ? ", peor clase " + fmt(worst) + "%" : ""), w, k, k > 0 ? "critical" : w > 0 ? "warn" : Scoring.coverageSeverity(cfg, project)));
            int wb = 0, kb = 0; double worstB = 100;
            for (Model.ClassMetrics c : classes) for (Model.Finding f : c.findings) if (f.metric().equals("coverage.branch")) { if (f.severity().equals("critical")) kb++; else wb++; worstB = Math.min(worstB, f.value().doubleValue()); }
            Number br = Json.num(cov, "branch");
            String brSev = br == null ? "ok" : br.doubleValue() < cfg.d("coverage.branch.critical") ? "critical" : br.doubleValue() < cfg.d("coverage.branch.warn") ? "warn" : "ok";
            rows.add(new Row("coverage.branch", "clase / proyecto", "", br == null ? "n/a" : "proyecto " + fmt(br.doubleValue()) + "%" + (kb + wb > 0 ? ", peor clase " + fmt(worstB) + "%" : ""), wb, kb, kb > 0 ? "critical" : wb > 0 ? "warn" : brSev));
        } else {
            rows.add(new Row("coverage.line", "clase / proyecto", "", "sin datos", 0, 0, "unknown"));
        }
        int pw = 0, pk = 0; double worstD = 0;
        for (Model.PackageMetrics p : packages) for (Model.Finding f : p.findings) { if (f.severity().equals("critical")) pk++; else pw++; worstD = Math.max(worstD, f.value().doubleValue()); }
        rows.add(new Row("distance", "paquete", "", pk + pw == 0 ? "-" : fmt(worstD), pw, pk, pk > 0 ? "critical" : pw > 0 ? "warn" : "ok"));
        rows.add(new Row("cycle", "paquete", "", cycles.isEmpty() ? "0" : cycles.size() + " grupos", 0, cycles.size(), cycles.isEmpty() ? "ok" : "critical"));
        String ds = scoring.duplicationSeverity(dup);
        rows.add(new Row("duplication", "proyecto", "", dup == null ? "sin datos" : fmt(dup.ratio()) + "%", ds.equals("warn") ? 1 : 0, ds.equals("critical") ? 1 : 0, dup == null ? "unknown" : ds));
        return rows;
    }

    interface MethodVal { long get(Model.MethodMetrics m); }
    interface ClassVal { long get(Model.ClassMetrics c); }

    static Row methodRow(String key, List<Model.MethodMetrics> methods, Config cfg, MethodVal v) {
        String tk = glossary(key).thresholdKey(); long warn = cfg.i(tk + ".warn"), crit = cfg.i(tk + ".critical");
        int w = 0, k = 0; long worst = 0;
        for (Model.MethodMetrics m : methods) { long x = v.get(m); worst = Math.max(worst, x); if (x >= crit) k++; else if (x >= warn) w++; }
        return new Row(key, "metodo", "", methods.isEmpty() ? "-" : String.valueOf(worst), w, k, k > 0 ? "critical" : w > 0 ? "warn" : "ok");
    }

    static Row classRow(String key, String tk, List<Model.ClassMetrics> classes, Config cfg, ClassVal v, String level) {
        long warn = cfg.i(tk + ".warn"), crit = cfg.i(tk + ".critical");
        int w = 0, k = 0; long worst = 0;
        for (Model.ClassMetrics c : classes) { long x = v.get(c); worst = Math.max(worst, x); if (x >= crit) k++; else if (x >= warn) w++; }
        return new Row(key, "clase", level, classes.isEmpty() ? "-" : String.valueOf(worst), w, k, k > 0 ? "critical" : w > 0 ? "warn" : "ok");
    }

    // ---- helpers ----
    static Glossary glossary(String key) { for (Glossary g : GLOSSARY) if (g.key().equals(key)) return g; return null; }
    static String thr(Config cfg, String key, String direction) { String v = cfg.s(key); return (direction.equals("low") ? "< " : ">= ") + v + (key.startsWith("coverage") ? "%" : key.startsWith("duplication") ? "%" : ""); }
    static String status(String sev) { return switch (sev) { case "critical" -> "critical"; case "warn" -> "warning"; case "unknown" -> "neutral"; default -> "good"; }; }
    static String badge(String status) {
        return switch (status) {
            case "critical" -> "<span class=\"badge critical\">✖ Incumple</span>";
            case "warning" -> "<span class=\"badge warning\">▲ Aviso</span>";
            case "neutral" -> "<span class=\"badge neutral\">– Sin datos</span>";
            default -> "<span class=\"badge good\">✔ Cumple</span>";
        };
    }
    static String cell(long v, Config cfg, String tk) {
        long warn = cfg.i(tk + ".warn"), crit = cfg.i(tk + ".critical");
        String cls = v >= crit ? " critical" : v >= warn ? " warning" : "";
        return "<td class=\"num" + cls + "\">" + v + "</td>";
    }
    static void tile(StringBuilder h, String label, String value, String sub, String status) {
        h.append("<div class=\"tile ").append(status).append("\"><div class=\"label\">").append(esc(label)).append("</div><div class=\"value\">").append(esc(value)).append("</div>");
        if (sub != null) h.append("<div class=\"sub\">").append(sub).append("</div>");
        h.append("</div>");
    }
    static String deltaTxt(Map<String, Object> prev, boolean comparable, String key, double cur, boolean upIsGood) {
        if (prev == null || !comparable) return null;
        Number p = Json.num(prev, key); if (p == null) return null;
        double d = cur - p.doubleValue(); if (Math.abs(d) < 1e-9) return "sin cambio vs anterior";
        boolean good = upIsGood ? d > 0 : d < 0;
        return "<span class=\"" + (good ? "up-good" : "up-bad") + "\">" + (d > 0 ? "+" : "") + fmt(d) + "</span> vs anterior";
    }
    static String fmt(double d) { return d == Math.rint(d) && Math.abs(d) < 1e9 ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.2f", d).replaceAll("0+$", "").replaceAll("\\.$", ""); }
    static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }

    static final String CSS = """
        :root{--bg:#fcfcfb;--surface:#fff;--ink:#1a1a19;--ink2:#4b4b48;--muted:#7a7a76;--line:#e4e4e0;--accent:#256abf;--accent-track:#cde2fb;--good:#0ca30c;--warning:#fab219;--critical:#d03b3b;--good-bg:#e9f7e9;--warning-bg:#fff4d6;--critical-bg:#fbe5e5;--neutral-bg:#f0f0ee}
        @media (prefers-color-scheme:dark){:root{--bg:#1a1a19;--surface:#232322;--ink:#f2f2ef;--ink2:#c9c9c4;--muted:#8f8f8a;--line:#343432;--accent:#6da7ec;--accent-track:#184f95;--good-bg:#173a17;--warning-bg:#3f3110;--critical-bg:#421a1a;--neutral-bg:#2a2a28}}
        *{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--ink);font:14px/1.5 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;padding-block:0 32px;padding-inline:clamp(16px,4vw,48px)}
        header{padding-block:24px 8px}h1{font-size:22px;margin:0;font-weight:600}h1 .repo{color:var(--accent)}.meta{color:var(--muted);margin:4px 0 0;font-size:13px}
        h2{font-size:17px;font-weight:600;margin:32px 0 8px;padding-top:12px;border-top:1px solid var(--line)}h3{font-size:14px;margin:12px 0 6px}.count{color:var(--muted);font-weight:400;font-size:13px;margin-left:6px}
        .lead{color:var(--ink2);margin:0 0 12px}.note{color:var(--ink2);background:var(--neutral-bg);padding:8px 12px;border-radius:6px}
        .tiles{display:grid;grid-template-columns:repeat(auto-fit,minmax(170px,1fr));gap:12px;margin-top:12px}
        .tile{background:var(--surface);border:1px solid var(--line);border-left:4px solid var(--muted);border-radius:8px;padding:12px 14px}.tile.good{border-left-color:var(--good)}.tile.warning{border-left-color:var(--warning)}.tile.critical{border-left-color:var(--critical)}
        .tile .label{color:var(--muted);font-size:12px}.tile .value{font-size:26px;font-weight:600;line-height:1.2;margin-top:2px}.tile .sub{color:var(--ink2);font-size:12px;margin-top:4px}
        .up-good{color:var(--good);font-weight:600}.up-bad{color:var(--critical);font-weight:600}
        table{width:100%;border-collapse:collapse;background:var(--surface);border:1px solid var(--line);border-radius:8px;overflow:hidden;font-size:13px}
        th,td{padding:7px 10px;text-align:left;vertical-align:top;border-bottom:1px solid var(--line)}th{background:var(--neutral-bg);color:var(--ink2);font-weight:600;white-space:nowrap;cursor:pointer;user-select:none}th.num,td.num{text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}
        tbody tr:last-child td{border-bottom:0}td.small{font-size:12px;color:var(--ink2)}td.warning{color:#8a5a00;font-weight:600}td.critical{color:var(--critical);font-weight:600}@media (prefers-color-scheme:dark){td.warning{color:var(--warning)}}
        code{font:12px/1.4 ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;word-break:break-all}
        .badge{display:inline-block;padding:1px 8px;border-radius:999px;font-size:12px;font-weight:600;white-space:nowrap}.badge.good{background:var(--good-bg);color:var(--good)}.badge.warning{background:var(--warning-bg);color:#8a5a00}.badge.critical{background:var(--critical-bg);color:var(--critical)}.badge.neutral{background:var(--neutral-bg);color:var(--muted)}
        @media (prefers-color-scheme:dark){.badge.warning{color:var(--warning)}}
        .tag{display:inline-block;background:var(--neutral-bg);color:var(--muted);border-radius:4px;padding:0 6px;font-size:11px;font-weight:500;margin-left:4px}.thr{color:var(--muted);font-size:12px;font-weight:400;margin-left:8px}
        td.meter{min-width:160px;white-space:nowrap}.track{display:inline-block;width:100px;height:8px;background:var(--accent-track);border-radius:4px;vertical-align:middle;margin-right:8px;overflow:hidden}.fill{display:block;height:100%;background:var(--accent);border-radius:4px}.val{font-variant-numeric:tabular-nums;font-weight:600}
        .warnings ul,.cycles{margin:0;padding-left:20px}.cycles li{margin:4px 0;list-style:none;padding-left:0}
        .glossary dt{font-weight:600;margin-top:16px;scroll-margin-top:16px}.glossary dd{margin:4px 0 0}.glossary dd p{margin:2px 0;color:var(--ink2)}
        footer{color:var(--muted);font-size:12px;margin-top:40px;padding-top:12px;border-top:1px solid var(--line)}
        section>table{display:block;overflow-x:auto}section>table thead,section>table tbody{display:table;width:100%;table-layout:auto}
        """;

    static final String JS = """
        document.querySelectorAll('table.sortable th').forEach((th,i)=>{th.title='Ordenar';th.addEventListener('click',()=>{const t=th.closest('table'),tb=t.tBodies[0],rows=[...tb.rows],num=th.classList.contains('num');const asc=th.dataset.asc!=='1';t.querySelectorAll('th').forEach(x=>delete x.dataset.asc);th.dataset.asc=asc?'1':'0';
        const key=r=>{const s=r.cells[i].textContent.trim().replace('%','');const n=parseFloat(s);return num&&!isNaN(n)?n:s.toLowerCase()};rows.sort((a,b)=>{const x=key(a),y=key(b);return (x<y?-1:x>y?1:0)*(asc?1:-1)});rows.forEach(r=>tb.appendChild(r))})});
        """;
}
