import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Punto de entrada. Uso:
 *   java -cp "<skill>/lib/*" <skill>/scripts/CodeMetrics.java --repo <ruta> [full | package <pkg> | diff [<base>]]
 *        [--coverage | --skip-coverage] [--with-it] [--quiet] [--set-baseline]
 * Escribe .metrics/latest.json, .metrics/REPORT.md, .metrics/history/ y no toca nada mas del repo.
 */
public final class CodeMetrics {
    static final String SCHEMA_VERSION = "1.0";

    // ---- argumentos ----
    static final class Args {
        Path repo = Path.of("").toAbsolutePath();
        String mode = "full"; String pkg = null; String base = null;
        Boolean coverage = null; boolean withIt = false; boolean quiet = false; boolean setBaseline = false; String print = null;
        static Args parse(String[] a) {
            Args r = new Args();
            for (int i = 0; i < a.length; i++) {
                switch (a[i]) {
                    case "--repo" -> r.repo = Path.of(a[++i]).toAbsolutePath().normalize();
                    case "--print" -> r.print = a[++i];
                    case "full" -> r.mode = "full";
                    case "package" -> { r.mode = "package"; r.pkg = a[++i]; }
                    case "diff" -> { r.mode = "diff"; if (i + 1 < a.length && !a[i + 1].startsWith("--")) r.base = a[++i]; }
                    case "--coverage" -> r.coverage = true;
                    case "--skip-coverage" -> r.coverage = false;
                    case "--with-it" -> r.withIt = true;
                    case "--quiet" -> r.quiet = true;
                    case "--set-baseline" -> r.setBaseline = true;
                    default -> throw new IllegalArgumentException("Argumento desconocido: " + a[i]);
                }
            }
            return r;
        }
    }

    public static void main(String[] argv) throws Exception {
        long t0 = System.currentTimeMillis();
        System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "error");
        Args args = Args.parse(argv);
        Path repo = args.repo;
        if (!Files.isRegularFile(repo.resolve("pom.xml"))) throw new IllegalStateException("No hay pom.xml en " + repo);
        Path metricsDir = repo.resolve(".metrics");
        if (args.print != null) { print(metricsDir.resolve("latest.json"), args.print); return; }
        Path skillDir = skillDir();
        Path workDir = metricsDir.resolve("work");
        Files.createDirectories(workDir);

        Config cfg = new Config(repo, skillDir.resolve("scripts/versions.properties"));
        List<String> warnings = new ArrayList<>();
        Git git = new Git(repo);
        if (git.available()) git.excludeMetricsDir(warnings);

        // ---- Maven: modulos, version, classpath ----
        Maven mvn = new Maven(repo);
        List<StaticAnalyzer.Module> modules = mvn.modules();
        String javaVersion = mvn.javaVersion();
        String auxCp = mvn.buildClasspath(modules, workDir, warnings);

        // ---- cobertura: decidir origen ----
        String coverageReason = null;
        boolean runTests;
        if (args.coverage != null) runTests = args.coverage;
        else if (args.quiet) { runTests = false; coverageReason = "modo --quiet sin --coverage"; }
        else runTests = true;
        boolean allFresh = true;
        for (StaticAnalyzer.Module m : modules) if (Files.isDirectory(m.dir().resolve("src/main/java")) && !Maven.isFresh(Maven.jacocoXml(m), m.dir())) allFresh = false;
        Model.TestsResult tests = null;
        String coverageSource = !runTests ? "none" : allFresh ? "reused" : "executed";
        if (runTests && !allFresh) {
            String jacocoVersion = mvn.jacocoVersionInPom();
            if (jacocoVersion == null) jacocoVersion = cfg.s("jacoco.version");
            int rc = mvn.runTestsWithJacoco(jacocoVersion, args.withIt, workDir);
            if (rc != 0) warnings.add("mvn test rc=" + rc + " (ver .metrics/work/mvn-test.log)");
        } else if (runTests && !args.quiet) {
            warnings.add("cobertura reutilizada: informes JaCoCo mas recientes que las fuentes");
        }
        List<Path> surefire = new ArrayList<>();
        for (StaticAnalyzer.Module m : modules) surefire.addAll(Maven.surefireDirs(m));
        tests = CoverageReader.readSurefire(surefire);
        boolean testsFailing = tests != null && (tests.failures() + tests.errors()) > 0;

        CoverageReader.Data cov = null;
        boolean anyJacoco = false;
        if (args.coverage == null && args.quiet) { /* sin cobertura */ }
        else if (args.coverage != null && !args.coverage) coverageReason = "--skip-coverage";
        else {
            cov = new CoverageReader.Data();
            for (StaticAnalyzer.Module m : modules) {
                Path x = Maven.jacocoXml(m);
                if (!Files.isRegularFile(x)) continue;
                anyJacoco = true;
                CoverageReader.Data d = CoverageReader.read(x);
                cov.byClass.putAll(d.byClass); cov.methodsByClass.putAll(d.methodsByClass);
                for (var e : d.byPackage.entrySet()) cov.byPackage.merge(e.getKey(), e.getValue(), Model.Coverage::plus);
                cov.total = cov.total.plus(d.total);
            }
            if (!anyJacoco) { cov = null; coverageReason = "sin informe jacoco.xml"; }
            else if (testsFailing) { cov = null; coverageReason = "tests fallando (" + tests.failures() + " failures, " + tests.errors() + " errors)"; }
        }

        // ---- analisis estatico ----
        StaticAnalyzer analyzer = new StaticAnalyzer(repo, cfg, modules);
        StaticAnalyzer.Result st = analyzer.run(javaVersion, auxCp, cfg.b("includeTests"));
        warnings.addAll(st.warnings());
        List<Model.ClassMetrics> classes = st.classes();

        // ---- churn ----
        Map<String, Integer> churn = git.available() ? git.churn(cfg.i("churn.days"), warnings) : Map.of();
        for (Model.ClassMetrics c : classes) c.churn = churn.getOrDefault(git.toGitPath(repo, c.file), 0);

        // ---- cobertura por clase ----
        if (cov != null) for (Model.ClassMetrics c : classes) c.coverage = cov.byClass.get(c.binaryName);

        // ---- scoring ----
        Scoring scoring = new Scoring(cfg);
        for (Model.ClassMetrics c : classes) scoring.scoreClass(c);

        // ---- paquetes ----
        List<Model.PackageMetrics> packages = packages(st, cov, scoring);
        List<Model.Cycle> cycles = cycles(st);

        // ---- duplicacion ----
        List<Path> mainSrc = new ArrayList<>();
        for (StaticAnalyzer.Module m : modules) { mainSrc.add(m.dir().resolve("src/main/java")); if (cfg.b("includeTests")) mainSrc.add(m.dir().resolve("src/test/java")); }
        Model.Duplication dup = CpdRunner.run(repo, mainSrc, cfg.i("cpd.minimumTokens"), st.totalLines(), workDir, warnings);

        // ---- ambito (package / diff) ----
        Set<String> changed = null;
        String baseUsed = null;
        if (args.mode.equals("diff")) {
            baseUsed = args.base != null ? args.base : git.resolveBase(cfg.list("diff.base"));
            if (baseUsed == null) { warnings.add("diff: ninguna base encontrada; se analiza todo"); }
            else { changed = new HashSet<>(); for (String f : git.changedFiles(baseUsed)) changed.add(f); }
        }
        final Set<String> changedFinal = changed;
        List<Model.ClassMetrics> scoped = classes.stream().filter(c ->
                args.mode.equals("package") ? c.pkg.equals(args.pkg) || c.pkg.startsWith(args.pkg + ".")
                : changedFinal == null || changedFinal.contains(git.toGitPath(repo, c.file))).toList();
        List<Model.Hotspot> hotspots = scoring.hotspots(scoped);

        // ---- construir informe ----
        String timestamp = OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("schemaVersion", SCHEMA_VERSION);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("repo", repo.getFileName().toString()); meta.put("root", repo.toString().replace('\\', '/'));
        meta.put("modules", modules.stream().map(StaticAnalyzer.Module::name).toList());
        meta.put("sha", git.sha()); meta.put("branch", git.branch()); meta.put("timestamp", timestamp);
        meta.put("mode", args.mode); meta.put("package", args.pkg); meta.put("base", baseUsed);
        meta.put("changedFiles", changed == null ? null : new ArrayList<>(new java.util.TreeSet<>(changed)));
        Map<String, Object> tools = new LinkedHashMap<>();
        tools.put("pmd", cfg.s("pmd.version")); tools.put("jacoco", cov == null ? null : cfg.s("jacoco.version")); tools.put("java", Runtime.version().toString()); tools.put("javaVersionAnalyzed", javaVersion);
        meta.put("tools", tools); meta.put("auxClasspath", auxCp != null);
        meta.put("coverageSource", cov == null ? "none" : coverageSource);
        report.put("meta", meta);
        report.put("thresholds", cfg.effectiveThresholds());

        int critical = 0, warn = 0, dataClasses = 0, methodCount = 0;
        for (Model.ClassMetrics c : scoped) {
            if (c.dataClass) dataClasses++;
            for (Model.Finding f : c.findings) { if (f.severity().equals("critical")) critical++; else if (f.severity().equals("warn")) warn++; }
            for (Model.MethodMetrics m : c.methods) { methodCount++; for (Model.Finding f : scoring.methodFindings(m)) { if (f.severity().equals("critical")) critical++; else if (f.severity().equals("warn")) warn++; } }
        }
        for (Model.PackageMetrics p : packages) for (Model.Finding f : p.findings) { if (f.severity().equals("critical")) critical++; else warn++; }
        critical += cycles.size();
        String dupSev = scoring.duplicationSeverity(dup);
        if (dupSev.equals("critical")) critical++; else if (dupSev.equals("warn")) warn++;
        Model.Coverage scopedCov = null;
        if (cov != null) { scopedCov = Model.Coverage.ZERO; for (Model.ClassMetrics c : scoped) if (c.coverage != null) scopedCov = scopedCov.plus(c.coverage); if (args.mode.equals("full")) scopedCov = cov.total; }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("classes", scoped.size()); summary.put("methods", methodCount); summary.put("packages", packages.size());
        summary.put("linesOfCode", st.totalLines()); summary.put("critical", critical); summary.put("warn", warn); summary.put("dataClasses", dataClasses);
        summary.put("coverage", scopedCov == null ? null : covMap(scopedCov, cfg));
        summary.put("coverageUnavailableReason", scopedCov == null ? coverageReason : null);
        summary.put("duplication", dup == null ? null : map("ratio", dup.ratio(), "blocks", dup.blocks().size(), "severity", dupSev));
        summary.put("cycles", cycles.size());
        report.put("summary", summary);
        report.put("tests", tests == null ? null : map("run", tests.run(), "failures", tests.failures(), "errors", tests.errors(), "skipped", tests.skipped(), "durationMs", tests.durationMs()));

        List<Object> pkgs = new ArrayList<>();
        for (Model.PackageMetrics p : packages) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", p.name); m.put("module", p.module); m.put("types", p.types); m.put("abstractTypes", p.abstractTypes); m.put("ca", p.ca); m.put("ce", p.ce);
            m.put("instability", p.instability); m.put("abstractness", p.abstractness); m.put("distance", p.distance);
            m.put("coverage", p.coverage == null ? null : covMap(p.coverage, cfg)); m.put("severity", p.severity); m.put("findings", findings(p.findings));
            pkgs.add(m);
        }
        report.put("packages", pkgs);
        report.put("packageCycles", cycles.stream().map(c -> (Object) map("packages", c.packages(), "severity", "critical", "suggestedAction", Scoring.ACTIONS.get("cycle"))).toList());

        List<Object> classList = new ArrayList<>(), methodList = new ArrayList<>();
        for (Model.ClassMetrics c : scoped.stream().sorted(Comparator.comparing((Model.ClassMetrics x) -> x.fqn)).toList()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("fqn", c.fqn); m.put("module", c.module); m.put("file", c.file); m.put("kind", c.kind); m.put("dataClass", c.dataClass);
            m.put("wmc", c.wmc); m.put("fanOut", c.fanOut); m.put("tcc", c.tcc < 0 ? null : c.tcc); m.put("woc", c.woc < 0 ? null : c.woc); m.put("noam", c.noam); m.put("nopa", c.nopa);
            m.put("atfd", c.atfd); m.put("loc", c.loc); m.put("ncss", c.ncss); m.put("dit", c.dit < 0 ? null : c.dit); m.put("rfc", c.rfc); m.put("methodsCount", c.methodsCount);
            m.put("methodStats", methodStats(c));
            m.put("coverage", c.coverage == null ? null : covMap(c.coverage, cfg)); m.put("churn", c.churn);
            m.put("severity", c.severity); m.put("hotspotScore", c.hotspotScore); m.put("findings", findings(c.findings));
            classList.add(m);
            for (Model.MethodMetrics mm : c.methods) {
                List<Model.Finding> f = scoring.methodFindings(mm);
                if (f.isEmpty()) continue;
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", mm.id()); x.put("class", c.fqn); x.put("name", mm.name()); x.put("signature", mm.signature()); x.put("line", mm.line()); x.put("endLine", mm.endLine());
                x.put("cyclo", mm.cyclo()); x.put("cognitive", mm.cognitive()); x.put("npath", mm.npath()); x.put("ncss", mm.ncss()); x.put("loc", mm.loc()); x.put("params", mm.params()); x.put("nesting", mm.nesting());
                x.put("coverage", methodCoverage(cov, c, mm, cfg));
                String sev = "ok"; for (Model.Finding y : f) sev = Model.worst(sev, y.severity());
                x.put("severity", sev); x.put("findings", findings(f));
                methodList.add(x);
            }
        }
        report.put("classes", classList);
        report.put("methods", methodList);
        report.put("duplication", dup == null ? null : dupMap(dup));
        report.put("hotspots", hotspots.stream().map(h -> (Object) map("rank", h.rank(), "class", h.classFqn(), "score", h.score(), "missedComplexity", h.missedComplexity(), "wmc", h.wmc(),
                "lineCoverage", h.lineCoverage(), "churn", h.churn(), "reasons", h.reasons(), "suggestedAction", h.suggestedAction())).toList());

        // ---- delta e historico ----
        Path latest = metricsDir.resolve("latest.json"), baseline = metricsDir.resolve("baseline.json");
        Map<String, Object> delta = new LinkedHashMap<>();
        Object previous = previousComparable(metricsDir.resolve("history"), latest, report);
        delta.put("previous", previous == null ? null : delta(previous, report));
        delta.put("baseline", Files.isRegularFile(baseline) ? delta(Json.parse(Files.readString(baseline)), report) : null);
        report.put("delta", delta);
        meta.put("durationMs", System.currentTimeMillis() - t0);
        meta.put("warnings", warnings);

        String json = Json.write(report);
        Files.writeString(latest, json);
        Path history = metricsDir.resolve("history"); Files.createDirectories(history);
        Files.writeString(history.resolve(OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-" + git.sha() + ".json"), json);
        prune(history, cfg.i("history.keep"));
        if (args.setBaseline) Files.writeString(baseline, json);
        if (!args.quiet) {
            Files.writeString(metricsDir.resolve("REPORT.md"), ReportWriter.write(report, scoped, packages, cycles, hotspots, dup, cfg));
            Files.writeString(metricsDir.resolve("REPORT.html"), HtmlReportWriter.write(report, scoped, packages, cycles, hotspots, dup, cfg));
        }

        // ---- salida ----
        Map<String, Object> prev = Json.obj(delta, "previous");
        StringBuilder line = new StringBuilder();
        line.append("critical ").append(prev == null ? "" : Json.num(prev, "critical") + "->").append(critical);
        line.append(" | warn ").append(prev == null ? "" : Json.num(prev, "warn") + "->").append(warn);
        line.append(" | coverage ").append(scopedCov == null ? "n/a" : (prev == null || Json.num(prev, "coverageLine") == null ? "" : Json.num(prev, "coverageLine") + "->") + Scoring.pct(scopedCov.line()) + "%");
        line.append(" | cycles ").append(cycles.size()).append(" | dup ").append(dup == null ? "n/a" : dup.ratio() + "%");
        if (prev != null) line.append(" | improved ").append(Json.arr(prev, "improved").size()).append(" worsened ").append(Json.arr(prev, "worsened").size());
        if (prev != null && !Boolean.TRUE.equals(prev.get("comparable"))) line.append(" | delta NO comparable (previo: modo ").append(Json.str(prev, "mode")).append(")");
        line.append(" | hotspots: ");
        for (int i = 0; i < Math.min(3, hotspots.size()); i++) { if (i > 0) line.append(", "); line.append(hotspots.get(i).classFqn()).append('(').append(hotspots.get(i).score()).append(')'); }
        System.out.println(line);
        if (!args.quiet) {
            System.out.println("JSON: " + latest + "\nMarkdown: " + metricsDir.resolve("REPORT.md") + "\nHTML: " + metricsDir.resolve("REPORT.html"));
            for (String w : warnings) System.out.println("aviso: " + w);
        }
    }

    /** --print <seccion>: imprime un bloque de latest.json sin analizar. Secciones: cualquier clave de primer nivel, `brief` (summary+hotspots+warnings+delta) o `class:<fqn>`/`method:<id>`. */
    static void print(Path latest, String section) throws IOException {
        if (!Files.isRegularFile(latest)) throw new IllegalStateException("No existe " + latest + "; ejecutar primero un analisis");
        Object report = Json.parse(Files.readString(latest));
        Object out;
        if (section.equals("brief")) {
            out = map("summary", Json.obj(report, "summary"), "hotspots", Json.arr(report, "hotspots"), "warnings", Json.arr(Json.obj(report, "meta"), "warnings"), "delta", Json.obj(report, "delta"), "tests", ((Map<?, ?>) report).get("tests"));
        } else if (section.startsWith("class:")) {
            String fqn = section.substring(6); out = null;
            for (Object o : Json.arr(report, "classes")) if (fqn.equals(Json.str(o, "fqn"))) out = o;
            List<Object> ms = new ArrayList<>(); for (Object o : Json.arr(report, "methods")) if (fqn.equals(Json.str(o, "class"))) ms.add(o);
            out = out == null ? null : map("class", out, "flaggedMethods", ms);
        } else if (section.startsWith("method:")) {
            String id = section.substring(7); out = null;
            for (Object o : Json.arr(report, "methods")) if (id.equals(Json.str(o, "id"))) out = o;
        } else {
            out = ((Map<?, ?>) report).get(section);
            if (out == null && !((Map<?, ?>) report).containsKey(section)) throw new IllegalArgumentException("Seccion desconocida: " + section + ". Validas: " + ((Map<?, ?>) report).keySet() + ", brief, class:<fqn>, method:<id>");
        }
        System.out.print(Json.write(out));
    }

    // ---- helpers de construccion ----
    static Path skillDir() {
        String src = System.getProperty("jdk.launcher.sourcefile");
        if (src != null) return Path.of(src).toAbsolutePath().getParent().getParent();
        String cp = System.getProperty("java.class.path");
        for (String p : cp.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) if (p.contains("pmd-java")) return Path.of(p).toAbsolutePath().getParent().getParent();
        throw new IllegalStateException("No se pudo determinar el directorio de la skill; ejecutar con `java -cp \"<skill>/lib/*\" <skill>/scripts/CodeMetrics.java`");
    }

    static Map<String, Object> map(Object... kv) { Map<String, Object> m = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]); return m; }

    static Map<String, Object> covMap(Model.Coverage c, Config cfg) {
        return map("line", Scoring.pct(c.line()), "branch", (c.branchesCovered() + c.branchesMissed()) == 0 ? null : Scoring.pct(c.branch()),
                "linesCovered", c.linesCovered(), "linesMissed", c.linesMissed(), "missedComplexity", c.complexityMissed(), "totalComplexity", c.complexityMissed() + c.complexityCovered());
    }

    static Object methodCoverage(CoverageReader.Data cov, Model.ClassMetrics c, Model.MethodMetrics m, Config cfg) {
        if (cov == null) return null;
        List<CoverageReader.MethodCov> list = cov.methodsByClass.get(c.binaryName);
        if (list == null) return null;
        String jname = m.name().equals(c.fqn.substring(c.fqn.lastIndexOf('.') + 1)) ? "<init>" : m.name();
        Model.Coverage best = null;
        for (CoverageReader.MethodCov mc : list) if (mc.name().equals(jname) && mc.line() >= m.line() && mc.line() <= Math.max(m.line(), m.endLine())) { best = mc.cov(); break; }
        return best == null ? null : covMap(best, cfg);
    }

    static List<Object> findings(List<Model.Finding> fs) {
        List<Object> out = new ArrayList<>();
        for (Model.Finding f : fs) out.add(map("metric", f.metric(), "value", f.value(), "threshold", f.threshold(), "severity", f.severity(), "suggestedAction", f.suggestedAction()));
        return out;
    }

    static Map<String, Object> methodStats(Model.ClassMetrics c) {
        int cycloMax = 0, cogMax = 0, locMax = 0, nestMax = 0; double cycloSum = 0;
        for (Model.MethodMetrics m : c.methods) { cycloMax = Math.max(cycloMax, m.cyclo()); cogMax = Math.max(cogMax, m.cognitive()); locMax = Math.max(locMax, m.loc()); nestMax = Math.max(nestMax, m.nesting()); cycloSum += m.cyclo(); }
        return map("count", c.methods.size(), "cycloMax", cycloMax, "cycloAvg", c.methods.isEmpty() ? 0 : Math.round(cycloSum / c.methods.size() * 100) / 100.0, "cognitiveMax", cogMax, "locMax", locMax, "nestingMax", nestMax);
    }

    static Map<String, Object> dupMap(Model.Duplication d) {
        List<Object> blocks = new ArrayList<>();
        for (Model.DupBlock b : d.blocks()) blocks.add(map("lines", b.lines(), "tokens", b.tokens(), "occurrences", b.occurrences().stream().map(o -> (Object) map("file", o.file(), "line", o.line(), "endLine", o.endLine())).toList()));
        return map("ratio", d.ratio(), "duplicatedLines", d.duplicatedLines(), "totalLines", d.totalLines(), "minimumTokens", d.minimumTokens(), "suggestedAction", Scoring.ACTIONS.get("duplication"), "blocks", blocks);
    }

    static List<Model.PackageMetrics> packages(StaticAnalyzer.Result st, CoverageReader.Data cov, Scoring scoring) {
        Set<String> project = st.packageTypes().keySet();
        Map<String, Integer> ca = new HashMap<>(), ce = new HashMap<>();
        for (var e : st.packageDeps().entrySet()) {
            if (!project.contains(e.getKey())) continue;
            for (String dep : e.getValue()) if (project.contains(dep)) { ce.merge(e.getKey(), 1, Integer::sum); ca.merge(dep, 1, Integer::sum); }
        }
        List<Model.PackageMetrics> out = new ArrayList<>();
        for (String name : new TreeMap<>(st.packageTypes()).keySet()) {
            int[] c = st.packageTypes().get(name);
            Model.PackageMetrics p = new Model.PackageMetrics();
            p.name = name; p.module = st.packageModule().get(name); p.types = c[0]; p.abstractTypes = c[1];
            p.ca = ca.getOrDefault(name, 0); p.ce = ce.getOrDefault(name, 0);
            p.abstractness = c[0] == 0 ? 0 : r2((double) c[1] / c[0]);
            p.instability = (p.ca + p.ce) == 0 ? 0 : r2((double) p.ce / (p.ca + p.ce));
            p.distance = r2(Math.abs(p.abstractness + p.instability - 1));
            p.coverage = cov == null ? null : cov.byPackage.get(name);
            scoring.scorePackage(p);
            out.add(p);
        }
        return out;
    }

    static double r2(double d) { return Math.round(d * 100) / 100.0; }

    /** SCCs de tamano >= 2 del grafo de paquetes del proyecto (Tarjan). */
    static List<Model.Cycle> cycles(StaticAnalyzer.Result st) {
        Set<String> nodes = st.packageTypes().keySet();
        Map<String, Integer> idx = new HashMap<>(), low = new HashMap<>(); Deque<String> stack = new ArrayDeque<>(); Set<String> on = new HashSet<>();
        List<List<String>> sccs = new ArrayList<>(); int[] counter = {0};
        for (String n : new TreeMap<>(st.packageTypes()).keySet()) if (!idx.containsKey(n)) strong(n, nodes, st.packageDeps(), idx, low, stack, on, sccs, counter);
        List<Model.Cycle> out = new ArrayList<>();
        for (List<String> s : sccs) if (s.size() >= 2) { s.sort(null); out.add(new Model.Cycle(s, st.packageModule().get(s.get(0)))); }
        out.sort(Comparator.comparing(c -> c.packages().get(0)));
        return out;
    }

    private static void strong(String v, Set<String> nodes, Map<String, Set<String>> deps, Map<String, Integer> idx, Map<String, Integer> low, Deque<String> stack, Set<String> on, List<List<String>> out, int[] c) {
        idx.put(v, c[0]); low.put(v, c[0]); c[0]++; stack.push(v); on.add(v);
        for (String w : deps.getOrDefault(v, Set.of())) {
            if (!nodes.contains(w)) continue;
            if (!idx.containsKey(w)) { strong(w, nodes, deps, idx, low, stack, on, out, c); low.put(v, Math.min(low.get(v), low.get(w))); }
            else if (on.contains(w)) low.put(v, Math.min(low.get(v), idx.get(w)));
        }
        if (low.get(v).equals(idx.get(v))) { List<String> scc = new ArrayList<>(); String w; do { w = stack.pop(); on.remove(w); scc.add(w); } while (!w.equals(v)); out.add(scc); }
    }

    /** Mismo modo, paquete, base y disponibilidad de cobertura: solo asi el delta compara lo mismo. */
    static boolean comparable(Object prev, Map<String, Object> cur) {
        Map<String, Object> pm = Json.obj(prev, "meta"), cm = Json.obj(cur, "meta");
        boolean prevCov = Json.obj(Json.obj(prev, "summary"), "coverage") != null, curCov = Json.obj(Json.obj(cur, "summary"), "coverage") != null;
        return java.util.Objects.equals(Json.str(pm, "mode"), Json.str(cm, "mode")) && java.util.Objects.equals(Json.str(pm, "package"), Json.str(cm, "package"))
                && java.util.Objects.equals(Json.str(pm, "base"), Json.str(cm, "base")) && prevCov == curCov;
    }

    /** Ultimo snapshot comparable del historico; si no hay ninguno, latest.json marcado como no comparable. */
    static Object previousComparable(Path history, Path latest, Map<String, Object> cur) throws IOException {
        if (Files.isDirectory(history)) {
            List<Path> files;
            try (Stream<Path> s = Files.list(history)) { files = s.filter(p -> p.toString().endsWith(".json")).sorted(Comparator.reverseOrder()).toList(); }
            for (Path p : files) {
                try { Object o = Json.parse(Files.readString(p)); if (comparable(o, cur)) return o; } catch (RuntimeException e) { /* snapshot corrupto: se ignora */ }
            }
        }
        return Files.isRegularFile(latest) ? Json.parse(Files.readString(latest)) : null;
    }

    /** Delta entre un informe anterior (parseado) y el actual (en construccion). */
    static Map<String, Object> delta(Object prev, Map<String, Object> cur) {
        Map<String, Object> pm = Json.obj(prev, "meta"), ps = Json.obj(prev, "summary"), cs = Json.obj(cur, "summary");
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("timestamp", Json.str(pm, "timestamp")); d.put("sha", Json.str(pm, "sha"));
        d.put("mode", Json.str(pm, "mode")); d.put("comparable", comparable(prev, cur));
        d.put("critical", Json.num(ps, "critical")); d.put("warn", Json.num(ps, "warn"));
        Map<String, Object> pc = Json.obj(ps, "coverage");
        d.put("coverageLine", pc == null ? null : Json.num(pc, "line"));
        d.put("criticalDelta", Json.num(ps, "critical") == null ? null : ((Number) cs.get("critical")).intValue() - Json.num(ps, "critical").intValue());
        d.put("warnDelta", Json.num(ps, "warn") == null ? null : ((Number) cs.get("warn")).intValue() - Json.num(ps, "warn").intValue());
        Map<String, Object> prevClasses = new HashMap<>();
        for (Object o : Json.arr(prev, "classes")) prevClasses.put(Json.str(o, "fqn"), o);
        List<Object> added = new ArrayList<>(), removed = new ArrayList<>(), improved = new ArrayList<>(), worsened = new ArrayList<>();
        Set<String> curNames = new HashSet<>();
        for (Object o : Json.arr(cur, "classes")) {
            String fqn = Json.str(o, "fqn"); curNames.add(fqn);
            Object p = prevClasses.get(fqn);
            if (p == null) { added.add(fqn); continue; }
            int sevPrev = Model.sev(Json.str(p, "severity")), sevCur = Model.sev(Json.str(o, "severity"));
            double scPrev = n(Json.num(p, "hotspotScore")), scCur = n(Json.num(o, "hotspotScore"));
            if (sevCur < sevPrev || (sevCur == sevPrev && scCur < scPrev)) improved.add(map("class", fqn, "severity", Json.str(p, "severity") + "->" + Json.str(o, "severity"), "score", scPrev + "->" + scCur));
            else if (sevCur > sevPrev || (sevCur == sevPrev && scCur > scPrev)) worsened.add(map("class", fqn, "severity", Json.str(p, "severity") + "->" + Json.str(o, "severity"), "score", scPrev + "->" + scCur));
        }
        for (String fqn : prevClasses.keySet()) if (!curNames.contains(fqn)) removed.add(fqn);
        d.put("added", added); d.put("removed", removed); d.put("improved", improved); d.put("worsened", worsened);
        return d;
    }

    static double n(Number x) { return x == null ? 0 : x.doubleValue(); }

    static void prune(Path history, int keep) throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(history)) { files = s.filter(p -> p.toString().endsWith(".json")).sorted().toList(); }
        for (int i = 0; i < files.size() - keep; i++) Files.deleteIfExists(files.get(i));
    }
}
