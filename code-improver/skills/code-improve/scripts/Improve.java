import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Helper determinista del bucle code-improve: estado, git, gate. Salida JSON en stdout; rc 1 con {"error": ...}.
 *   java <skill>/scripts/Improve.java <subcomando> --repo <ruta> [opciones]
 * Subcomandos: init, status, next, gate, commit, revert, record-plan, report.
 */
public final class Improve {
    static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");
    static final String BRANCH_PREFIX = "feature/refactor-metrics-";
    static String MODEL_USED;

    public static void main(String[] argv) throws Exception {
        if (argv.length == 0) fail("Uso: Improve.java <init|status|next|gate|commit|revert|record-plan|report> --repo <ruta> [opciones]");
        Map<String, String> opt = new LinkedHashMap<>();
        List<String> mode = new ArrayList<>();
        for (int i = 1; i < argv.length; i++) {
            String a = argv[i];
            switch (a) {
                case "--repo", "--iterations", "--target", "--iteration", "--summary", "--reason", "--mode", "--gate-output", "--branch", "--model" -> opt.put(a.substring(2), argv[++i]);
                case "--dry-run" -> opt.put("dry-run", "true");
                case "full" -> mode.add("full");
                case "package" -> { mode.add("package"); mode.add(argv[++i]); }
                case "diff" -> { mode.add("diff"); if (i + 1 < argv.length && !argv[i + 1].startsWith("--")) mode.add(argv[++i]); }
                default -> fail("Opcion desconocida: " + a);
            }
        }
        if (!opt.containsKey("repo")) fail("Falta --repo");
        Path repo = Path.of(opt.get("repo")).toAbsolutePath().normalize();
        if (!Files.isRegularFile(repo.resolve("pom.xml"))) fail("No hay pom.xml en " + repo);
        Ctx c = new Ctx(repo);
        MODEL_USED = opt.get("model");
        if (argv[0].equals("prompt")) { System.out.print(prompt(c, opt.getOrDefault("mode", "normal"), opt.getOrDefault("gate-output", ""))); return; }
        Object out = switch (argv[0]) {
            case "init" -> init(c, opt, mode);
            case "status" -> c.state();
            case "next" -> next(c);
            case "gate" -> gate(c, req(opt, "target"));
            case "commit" -> commit(c, req(opt, "target"), Integer.parseInt(req(opt, "iteration")), opt.getOrDefault("summary", ""));
            case "revert" -> revert(c, req(opt, "target"), Integer.parseInt(req(opt, "iteration")), opt.getOrDefault("reason", "gate fallido"));
            case "record-plan" -> recordPlan(c, req(opt, "target"), Integer.parseInt(req(opt, "iteration")), opt.getOrDefault("summary", ""));
            case "report" -> report(c);
            default -> { fail("Subcomando desconocido: " + argv[0]); yield null; }
        };
        System.out.print(Json.write(out));
    }

    static String req(Map<String, String> opt, String k) { if (!opt.containsKey(k)) fail("Falta --" + k); return opt.get(k); }
    static void fail(String msg) { System.out.print(Json.write(Map.of("error", msg))); System.exit(1); }

    // ---------------------------------------------------------------- contexto
    static final class Ctx {
        final Path repo, metrics, stateFile, latest, baseline;
        Ctx(Path repo) { this.repo = repo; metrics = repo.resolve(".metrics"); stateFile = metrics.resolve("improve-state.json"); latest = metrics.resolve("latest.json"); baseline = metrics.resolve("baseline.json"); }

        @SuppressWarnings("unchecked")
        Map<String, Object> state() throws IOException {
            if (!Files.isRegularFile(stateFile)) fail("No hay estado; ejecutar init primero (" + stateFile + ")");
            return (Map<String, Object>) Json.parse(Files.readString(stateFile));
        }
        void save(Map<String, Object> s) throws IOException { Files.createDirectories(metrics); Files.writeString(stateFile, Json.write(s)); }
        Object latest() throws IOException { if (!Files.isRegularFile(latest)) fail("No existe " + latest); return Json.parse(Files.readString(latest)); }
        Object baseline() throws IOException { if (!Files.isRegularFile(baseline)) fail("No existe " + baseline + "; ejecutar init"); return Json.parse(Files.readString(baseline)); }

        @SuppressWarnings("unchecked")
        List<String> mode() throws IOException { return (List<String>) (List<?>) Json.arr(state(), "mode"); }

        // ---- git ----
        String git(String... args) { return exec(repo, prepend("git", args), 120); }
        String gitOrFail(String... args) { String r = git(args); if (r == null) fail("git " + String.join(" ", args) + " fallo"); return r; }
        boolean dirty() {
            String s = gitOrFail("status", "--porcelain");
            for (String l : s.split("\\R")) if (!l.isBlank() && !l.substring(3).startsWith(".metrics")) return true;
            return false;
        }

        /** Anade patrones a .git/info/exclude (local, sin huella en el repo). */
        void excludeLocally(String... patterns) {
            try {
                String gitDir = git("rev-parse", "--git-common-dir");
                if (gitDir == null) return;
                Path info = repo.resolve(gitDir.trim()).normalize().resolve("info");
                Files.createDirectories(info);
                Path exclude = info.resolve("exclude");
                String content = Files.exists(exclude) ? Files.readString(exclude) : "";
                StringBuilder add = new StringBuilder();
                for (String p : patterns) if (content.lines().noneMatch(l -> l.trim().equals(p))) add.append(p).append('\n');
                if (add.length() > 0) Files.writeString(exclude, content + (content.isEmpty() || content.endsWith("\n") ? "" : "\n") + add);
            } catch (IOException e) { fail("No se pudo escribir .git/info/exclude: " + e.getMessage()); }
        }

        String simpleName(String fqn) { return fqn.substring(fqn.lastIndexOf('.') + 1); }

        /** Opcion de .metrics/config.properties del repo, con default. */
        String prop(String key, String def) {
            Path p = metrics.resolve("config.properties");
            if (!Files.isRegularFile(p)) return def;
            try (java.io.InputStream in = Files.newInputStream(p)) { java.util.Properties props = new java.util.Properties(); props.load(in); return props.getProperty(key, def).trim(); }
            catch (IOException e) { return def; }
        }

        // ---- code-metrics ----
        Path metricsSkill() {
            String env = System.getenv("CODE_METRICS_DIR");
            if (env != null && Files.isDirectory(Path.of(env))) return Path.of(env);
            String src = System.getProperty("jdk.launcher.sourcefile");
            Path here = src != null ? Path.of(src).toAbsolutePath().getParent().getParent() : Path.of(System.getProperty("user.home"), ".claude", "skills", "code-improve");
            Path sib = here.resolveSibling("code-metrics");
            if (!Files.isRegularFile(sib.resolve("scripts/CodeMetrics.java"))) fail("No se encuentra la skill code-metrics en " + sib);
            return sib;
        }
        /** Ejecuta code-metrics; devuelve la primera linea (delta) o null si rc != 0. */
        String codeMetrics(List<String> mode, String... flags) {
            Path cm = metricsSkill();
            List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "--enable-native-access=ALL-UNNAMED",
                    "-cp", cm.resolve("lib").toString() + java.io.File.separator + "*", cm.resolve("scripts/CodeMetrics.java").toString(), "--repo", repo.toString()));
            cmd.addAll(mode); cmd.addAll(List.of(flags));
            String out = exec(repo, cmd.toArray(String[]::new), 90 * 60);
            if (out == null) return null;
            for (String l : out.split("\\R")) if (l.startsWith("critical ")) return l.trim();
            return out.trim();
        }
    }

    static String[] prepend(String head, String[] rest) { String[] a = new String[rest.length + 1]; a[0] = head; System.arraycopy(rest, 0, a, 1, rest.length); return a; }

    static String exec(Path dir, String[] cmd, int timeoutSeconds) {
        try {
            Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(false).start();
            java.util.concurrent.CompletableFuture<byte[]> err = java.util.concurrent.CompletableFuture.supplyAsync(() -> { try { return p.getErrorStream().readAllBytes(); } catch (IOException e) { return new byte[0]; } });
            byte[] out = p.getInputStream().readAllBytes();
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
            err.get(5, TimeUnit.SECONDS);
            return p.exitValue() == 0 ? new String(out, StandardCharsets.UTF_8) : null;
        } catch (Exception e) { return null; }
    }

    // ---------------------------------------------------------------- init
    static Map<String, Object> init(Ctx c, Map<String, String> opt, List<String> mode) throws IOException {
        if (c.git("rev-parse", "--git-dir") == null) fail("El repo no es un repositorio git");
        c.excludeLocally("target/", "**/target/");
        if (c.dirty()) fail("Arbol de trabajo con cambios sin commitear; commitea o descarta antes de empezar");
        if (mode.isEmpty()) mode.add("full");
        String current = c.gitOrFail("rev-parse", "--abbrev-ref", "HEAD").trim();
        String wanted = opt.getOrDefault("branch", BRANCH_PREFIX + OffsetDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")));
        String branch = current;
        boolean created = false;
        boolean alreadyOnLoopBranch = current.equals(wanted) || (!opt.containsKey("branch") && current.startsWith(BRANCH_PREFIX));
        if (!alreadyOnLoopBranch) {
            branch = wanted;
            if (c.git("rev-parse", "--verify", "--quiet", branch) != null) c.gitOrFail("checkout", branch);
            else { c.gitOrFail("checkout", "-b", branch); created = true; }
        }
        String line = c.codeMetrics(mode, "--set-baseline");
        if (line == null) fail("code-metrics fallo al fijar el baseline (ver .metrics/work/)");
        Object base = c.baseline();
        if (Json.obj(Json.obj(base, "summary"), "coverage") == null) fail("El baseline no tiene cobertura (" + Json.str(Json.obj(base, "summary"), "coverageUnavailableReason") + "); el gate no seria comparable. Arregla la suite primero.");

        Map<String, Object> s;
        if (Files.isRegularFile(c.stateFile) && branch.equals(Json.str(readState(c), "branch"))) s = readState(c);
        else { s = new LinkedHashMap<>(); s.put("done", new ArrayList<>()); s.put("skipped", new ArrayList<>()); s.put("planned", new ArrayList<>()); s.put("log", new ArrayList<>()); }
        s.put("repo", c.repo.getFileName().toString()); s.put("branch", branch); s.put("baseSha", Json.str(Json.obj(base, "meta"), "sha"));
        s.put("mode", new ArrayList<>(mode)); s.put("iterations", Integer.parseInt(opt.getOrDefault("iterations", "5")));
        boolean dryRun = "true".equals(opt.get("dry-run"));
        s.put("dryRun", dryRun);
        if (!dryRun) s.put("planned", new ArrayList<>());
        s.put("startedAt", now());
        // el presupuesto cuenta desde este init: lo hecho en pasadas anteriores sobre la misma rama no lo consume
        int already = Json.arr(s, "done").size() + Json.arr(s, "skipped").size() + (dryRun ? Json.arr(s, "planned").size() : 0);
        s.put("runOffset", already);
        s.put("runLogStart", Json.arr(s, "log").size());
        c.save(s);
        return map("branch", branch, "created", created, "baseSha", s.get("baseSha"), "mode", mode, "iterations", s.get("iterations"), "baselineLine", line,
                "baselineCritical", Json.num(Json.obj(base, "summary"), "critical"), "hotspots", Json.arr(base, "hotspots").size());
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> readState(Ctx c) throws IOException { return (Map<String, Object>) Json.parse(Files.readString(c.stateFile)); }

    // ---------------------------------------------------------------- next
    static Map<String, Object> next(Ctx c) throws IOException {
        Map<String, Object> s = c.state();
        Set<String> used = new HashSet<>();
        for (String k : Boolean.TRUE.equals(s.get("dryRun")) ? List.of("done", "skipped", "planned") : List.of("done", "skipped")) for (Object o : Json.arr(s, k)) used.add(Json.str(o, "fqn"));
        int iteration = used.size() + 1;
        int budget = Json.num(s, "iterations").intValue();
        int offset = Json.num(s, "runOffset") == null ? 0 : Json.num(s, "runOffset").intValue();
        if (used.size() - offset >= budget) return map("done", true, "reason", "presupuesto agotado (" + budget + " iteraciones en esta pasada)");
        List<Object> log = Json.arr(s, "log");
        int logStart = Json.num(s, "runLogStart") == null ? 0 : Json.num(s, "runLogStart").intValue();
        if (log.size() - logStart >= 2 && "skipped".equals(Json.str(log.get(log.size() - 1), "result")) && "skipped".equals(Json.str(log.get(log.size() - 2), "result")))
            return map("done", true, "reason", "dos iteraciones seguidas descartadas");
        if (log.size() - logStart >= 2 && Boolean.TRUE.equals(((Map<?, ?>) log.get(log.size() - 1)).get("trivial")) && Boolean.TRUE.equals(((Map<?, ?>) log.get(log.size() - 2)).get("trivial")))
            return map("done", true, "reason", "dos iteraciones seguidas triviales (solo tests en clases que ya cumplian todos los umbrales): el refactor esta hecho");
        double minScore = Double.parseDouble(c.prop("stop.minScore", "10"));
        int minMissed = Integer.parseInt(c.prop("stop.minMissedComplexity", "5"));
        Object latest = c.latest();
        for (Object h : Json.arr(latest, "hotspots")) {
            String fqn = Json.str(h, "class");
            if (used.contains(fqn)) continue;
            Object cls = findClass(latest, fqn);
            if (cls == null) continue;
            double score = Json.num(h, "score") == null ? 0 : Json.num(h, "score").doubleValue();
            Number missed = Json.num(h, "missedComplexity");
            if (score < minScore || (missed != null && missed.intValue() < minMissed))
                return map("done", true, "reason", "hotspot restante trivial (" + fqn + ": score " + score + ", complejidad no cubierta " + (missed == null ? "n/a" : missed) + "; minimos " + minScore + " / " + minMissed + "): el refactor esta hecho");
            List<Object> flagged = new ArrayList<>();
            for (Object m : Json.arr(latest, "methods")) if (fqn.equals(Json.str(m, "class"))) flagged.add(m);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("iteration", iteration); out.put("budget", budget); out.put("fqn", fqn); out.put("file", Json.str(cls, "file")); out.put("module", Json.str(cls, "module"));
            out.put("action", Json.str(h, "suggestedAction")); out.put("reasons", Json.arr(h, "reasons")); out.put("score", Json.num(h, "score"));
            out.put("class", cls); out.put("flaggedMethods", flagged);
            out.put("remaining", Json.arr(latest, "hotspots").size() - used.size());
            out.put("mode", Json.arr(s, "mode"));
            out.put("simpleName", c.simpleName(fqn));
            out.put("codeMetricsDir", c.metricsSkill().toString().replace('\\', '/'));
            ModelChoice mc = chooseModel(c, cls, flagged);
            out.put("suggestedModel", mc.model()); out.put("suggestedModelReason", mc.reason()); out.put("suggestedModelRepair", c.prop("model.risk", "fable"));
            return out;
        }
        return map("done", true, "reason", "no quedan hotspots pendientes");
    }

    static Object findClass(Object report, String fqn) { for (Object o : Json.arr(report, "classes")) if (fqn.equals(Json.str(o, "fqn"))) return o; return null; }

    record ModelChoice(String model, String reason) {}

    /** Iteracion trivial: la clase ya cumplia todos los umbrales en el baseline (solo le faltaban tests). */
    static boolean isTrivial(Object baseline, String fqn) {
        Object cls = findClass(baseline, fqn);
        if (cls == null) return false;
        for (Object f : Json.arr(cls, "findings")) { String m = Json.str(f, "metric"); if (m != null && !m.startsWith("coverage") && !m.equals("dataClass")) return false; }
        for (Object m : Json.arr(baseline, "methods")) if (fqn.equals(Json.str(m, "class"))) return false;
        return true;
    }

    /**
     * Modelo del ejecutor segun el trabajo esperado:
     *  risk     -> clase grande o compleja con poca cobertura, o paquete sensible (seguridad, tokens, transacciones)
     *  refactor -> hay metodos sobre umbral o hallazgos de estructura (wmc, fanOut, loc)
     *  tests    -> solo cobertura en una clase pequena
     * Overrides en .metrics/config.properties: model.tests, model.refactor, model.risk, model.riskPackages
     */
    static ModelChoice chooseModel(Ctx c, Object cls, List<Object> flagged) {
        String tests = c.prop("model.tests", "sonnet"), refactor = c.prop("model.refactor", "opus"), risk = c.prop("model.risk", "fable");
        int loc = Json.num(cls, "loc") == null ? 0 : Json.num(cls, "loc").intValue();
        int wmc = Json.num(cls, "wmc") == null ? 0 : Json.num(cls, "wmc").intValue();
        Map<String, Object> cov = Json.obj(cls, "coverage");
        double line = cov == null || Json.num(cov, "line") == null ? 100 : Json.num(cov, "line").doubleValue();
        boolean structural = false;
        for (Object f : Json.arr(cls, "findings")) { String m = Json.str(f, "metric"); if (m != null && !m.startsWith("coverage") && !m.equals("dataClass")) structural = true; }
        boolean testsOnly = flagged.isEmpty() && !structural && loc <= 120;
        if (testsOnly) return new ModelChoice(tests, "solo cobertura, clase pequena (loc " + loc + ", wmc " + wmc + ")");
        String fqn = String.valueOf(Json.str(cls, "fqn")).toLowerCase(java.util.Locale.ROOT);
        for (String pkg : c.prop("model.riskPackages", "saml,tokens,authorizations,springsecurity,security,transaction").split("\\s*,\\s*"))
            if (!pkg.isBlank() && fqn.contains("." + pkg.toLowerCase(java.util.Locale.ROOT) + ".")) return new ModelChoice(risk, "paquete sensible '" + pkg + "'");
        if ((loc > 200 || wmc > 30) && line < 30) return new ModelChoice(risk, "clase grande (loc " + loc + ", wmc " + wmc + ") con cobertura " + line + "%");
        if (!flagged.isEmpty() || structural) return new ModelChoice(refactor, flagged.isEmpty() ? "hallazgos de estructura en la clase" : flagged.size() + " metodo(s) sobre umbral");
        return new ModelChoice(tests, "solo cobertura, clase pequena (loc " + loc + ", wmc " + wmc + ")");
    }

    // ---------------------------------------------------------------- prompt
    /** Prompt del ejecutor ya relleno a partir de `next`. Modos: normal | dry-run | repair (con --gate-output). */
    static String prompt(Ctx c, String mode, String gateOutput) throws IOException {
        Map<String, Object> n = next(c);
        if (Boolean.TRUE.equals(n.get("done"))) fail("No hay candidato: " + n.get("reason"));
        String fqn = String.valueOf(n.get("fqn")), simple = c.simpleName(fqn);
        Path plan = c.metrics.resolve("improve").resolve(n.get("iteration") + "-" + simple + ".md");
        StringBuilder p = new StringBuilder();
        Map<String, Object> st = c.state();
        int offset = Json.num(st, "runOffset") == null ? 0 : Json.num(st, "runOffset").intValue();
        int inRun = ((Number) n.get("iteration")).intValue() - offset;
        p.append("Iteracion ").append(n.get("iteration")).append(" (").append(inRun).append('/').append(n.get("budget")).append(" de esta pasada) del bucle code-improve. Modo: ").append(mode).append(".\n\n");
        p.append("Repo: ").append(c.repo.toString().replace('\\', '/')).append("\nTrabaja desde esa raiz. Lee primero ").append(c.repo.resolve("CLAUDE.md").toString().replace('\\', '/')).append(" si existe.\n\n");
        p.append("Clase objetivo: ").append(fqn).append("\nFichero: ").append(n.get("file")).append("\nAccion sugerida por code-metrics: ").append(n.get("action")).append("\nMotivos: ").append(String.join("; ", Json.arr(n, "reasons").stream().map(String::valueOf).toList())).append("\n\n");
        p.append("Metricas actuales de la clase (JSON de code-metrics):\n").append(Json.write(n.get("class")));
        p.append("\nMetodos por encima de umbral:\n").append(Json.arr(n, "flaggedMethods").isEmpty() ? "ninguno\n" : Json.write(n.get("flaggedMethods")));
        p.append("\nDefiniciones y umbrales: ").append(n.get("codeMetricsDir")).append("/references/contract.md\n\n");
        if (Files.isRegularFile(plan)) p.append("Ya existe un plan previo (de un dry-run) en ").append(plan.toString().replace('\\', '/')).append(": leelo y ejecutalo, ajustandolo si el codigo dice otra cosa.\n\n");
        switch (mode) {
            case "dry-run" -> p.append("MODO DRY-RUN: no edites ningun fichero de src/. Solo lee, analiza y escribe el plan en ").append(plan.toString().replace('\\', '/'))
                    .append(". Devuelve el resumen con resultado: ok y los movimientos que HARIAS, o resultado: skipped con motivo_skip si la clase no debe tocarse.\n");
            case "repair" -> p.append("MODO REPAIR: tu iteracion anterior sobre esta clase no paso el gate. Salida del gate:\n").append(gateOutput)
                    .append("\nArregla exactamente eso (tests rotos o metrica empeorada) sin ampliar el alcance. Si no es arreglable en un paso, devuelve resultado: skipped con el motivo.\n");
            default -> p.append("Ejecuta el orden de trabajo completo. Plan en ").append(plan.toString().replace('\\', '/')).append(".\n");
        }
        p.append("\nIdioma: todo el codigo que escribas o modifiques en src/ (clases, tests, nombres, comentarios, Javadoc, @DisplayName) va en ingles. El plan y el resumen, en espanol.\n");
        p.append("\nTermina con el resumen en el formato obligatorio de tu definicion. No hagas commit.\n");
        return p.toString();
    }

    // ---------------------------------------------------------------- gate
    static Map<String, Object> gate(Ctx c, String target) throws IOException {
        List<String> mode = c.mode();
        Object base = c.baseline();
        Map<String, Object> before = summarize(findClass(base, target));
        String line = c.codeMetrics(mode, "--quiet", "--coverage");
        List<String> reasons = new ArrayList<>();
        if (line == null) reasons.add("code-metrics fallo (rc != 0); ver .metrics/work/mvn-test.log");
        Object latest = c.latest();
        Map<String, Object> tests = Json.obj(latest, "tests");
        if (tests == null) reasons.add("sin resultados de tests (surefire no genero informes)");
        else if (Json.num(tests, "failures").intValue() + Json.num(tests, "errors").intValue() > 0) reasons.add("tests fallando: " + Json.num(tests, "failures") + " failures, " + Json.num(tests, "errors") + " errors (ver target/surefire-reports)");
        Map<String, Object> delta = Json.obj(Json.obj(latest, "delta"), "baseline");
        if (delta == null) reasons.add("sin delta.baseline: falta baseline.json");
        else {
            if (!Boolean.TRUE.equals(delta.get("comparable"))) reasons.add("delta no comparable con el baseline (modo o cobertura distintos)");
            boolean improved = Json.arr(delta, "improved").stream().anyMatch(o -> target.equals(Json.str(o, "class")));
            boolean removed = Json.arr(delta, "removed").contains(target);
            if (!improved && !removed) reasons.add("objetivo " + target + " no mejorado ni eliminado");
            Set<String> baseClasses = new HashSet<>();
            for (Object o : Json.arr(base, "classes")) baseClasses.add(Json.str(o, "fqn"));
            List<String> worsened = new ArrayList<>();
            for (Object o : Json.arr(delta, "worsened")) if (baseClasses.contains(Json.str(o, "class"))) worsened.add(Json.str(o, "class") + " " + Json.str(o, "severity") + " score " + Json.str(o, "score"));
            if (!worsened.isEmpty()) reasons.add("clases preexistentes empeoradas: " + String.join("; ", worsened));
            int critBase = Json.num(Json.obj(base, "summary"), "critical").intValue(), critNow = Json.num(Json.obj(latest, "summary"), "critical").intValue();
            if (critNow > critBase) reasons.add("critical sube " + critBase + " -> " + critNow);
        }
        Map<String, Object> after = summarize(findClass(latest, target));
        return map("passed", reasons.isEmpty(), "reasons", reasons, "tests", tests, "line", line, "target", target, "before", before, "after", after,
                "newClasses", delta == null ? List.of() : Json.arr(delta, "added"));
    }

    static Map<String, Object> summarize(Object cls) {
        if (cls == null) return null;
        Map<String, Object> cov = Json.obj(cls, "coverage");
        return map("wmc", Json.num(cls, "wmc"), "fanOut", Json.num(cls, "fanOut"), "loc", Json.num(cls, "loc"), "cycloMax", Json.num(Json.obj(cls, "methodStats"), "cycloMax"),
                "lineCoverage", cov == null ? null : Json.num(cov, "line"), "missedComplexity", cov == null ? null : Json.num(cov, "missedComplexity"),
                "severity", Json.str(cls, "severity"), "hotspotScore", Json.num(cls, "hotspotScore"));
    }

    // ---------------------------------------------------------------- commit / revert / plan
    static final List<String> FORBIDDEN = List.of("pom.xml", ".yml", ".yaml", ".properties", "/db/migration/", "/db/changelog/", "/liquibase/", "/flyway/", "/target/", "/.metrics/", "/build/");

    static Map<String, Object> commit(Ctx c, String target, int iteration, String summary) throws IOException {
        c.gitOrFail("add", "-A", "--", ".");
        String staged = c.gitOrFail("diff", "--cached", "--name-only");
        List<String> files = new ArrayList<>(), forbidden = new ArrayList<>();
        for (String f : staged.split("\\R")) {
            if (f.isBlank()) continue;
            files.add(f.trim());
            String norm = "/" + f.trim().replace('\\', '/');
            for (String p : FORBIDDEN) if (norm.endsWith(p) || norm.contains(p)) forbidden.add(f.trim());
        }
        if (files.isEmpty()) { fail("Nada que commitear"); }
        if (!forbidden.isEmpty()) { c.gitOrFail("reset", "-q"); fail("Ficheros prohibidos modificados: " + forbidden + ". Revertir la iteracion."); }
        Map<String, Object> g = gateSnapshot(c, target);
        Map<String, Object> st = c.state();
        int offset = Json.num(st, "runOffset") == null ? 0 : Json.num(st, "runOffset").intValue();
        String msg = message(target, iteration - offset, Json.num(st, "iterations").intValue(), Json.str(st, "baseSha"), summary, Json.obj(g, "before"), Json.obj(g, "after"));
        Path tmp = Files.createTempFile("improve-msg", ".txt");
        Files.writeString(tmp, msg);
        c.gitOrFail("commit", "-q", "-F", tmp.toString());
        Files.deleteIfExists(tmp);
        String sha = c.gitOrFail("rev-parse", "--short", "HEAD").trim();
        Map<String, Object> s = c.state();
        Json.arr(s, "done").add(map("fqn", target, "iteration", iteration, "commit", sha, "model", MODEL_USED, "summary", summary, "files", files, "before", g.get("before"), "after", g.get("after"), "at", now()));
        Json.arr(s, "log").add(map("iteration", iteration, "fqn", target, "result", "done", "commit", sha, "model", MODEL_USED, "trivial", isTrivial(c.baseline(), target)));
        c.save(s);
        return map("commit", sha, "files", files, "message", msg);
    }

    /** Antes/despues del objetivo leyendo baseline.json y latest.json ya existentes (sin volver a medir). */
    static Map<String, Object> gateSnapshot(Ctx c, String target) throws IOException {
        return map("before", summarize(findClass(c.baseline(), target)), "after", summarize(findClass(c.latest(), target)));
    }

    static String message(String fqn, int iteration, int budget, String baseSha, String summary, Map<String, Object> b, Map<String, Object> a) {
        String simple = fqn.substring(fqn.lastIndexOf('.') + 1);
        String pkg = fqn.substring(0, Math.max(0, fqn.lastIndexOf('.')));
        String scope = pkg.substring(pkg.lastIndexOf('.') + 1);
        StringBuilder m = new StringBuilder("refactor(").append(scope).append("): ").append(simple);
        if (!summary.isBlank()) {
            String s = summary.trim();
            if (s.length() > 72) { int cut = s.lastIndexOf(' ', 72); s = s.substring(0, cut > 40 ? cut : 72); }
            m.append(" - ").append(s);
        }
        m.append("\n\n");
        if (a == null) m.append("clase eliminada/partida; antes: ").append(fmt(b)).append('\n');
        else m.append((pair("wmc", b, a) + pair("fanOut", b, a) + pair("cyclo max", "cycloMax", b, a) + pair("cobertura", "lineCoverage", b, a, "%") + pair("compl. no cubierta", "missedComplexity", b, a)).replaceAll(", $", "")).append('\n');
        m.append("code-metrics iteracion ").append(iteration).append('/').append(budget).append(", baseline ").append(baseSha).append('\n');
        return m.toString();
    }
    static String pair(String k, Map<String, Object> b, Map<String, Object> a) { return pair(k, k, b, a, ""); }
    static String pair(String label, String k, Map<String, Object> b, Map<String, Object> a) { return pair(label, k, b, a, ""); }
    static String pair(String label, String k, Map<String, Object> b, Map<String, Object> a, String unit) {
        Object x = b == null ? null : b.get(k), y = a == null ? null : a.get(k);
        if (x == null && y == null) return "";
        return label + " " + (x == null ? "-" : x) + unit + "->" + (y == null ? "-" : y) + unit + ", ";
    }
    static String fmt(Map<String, Object> m) { return m == null ? "-" : "wmc " + m.get("wmc") + ", fanOut " + m.get("fanOut") + ", cobertura " + m.get("lineCoverage") + "%"; }

    static Map<String, Object> revert(Ctx c, String target, int iteration, String reason) throws IOException {
        c.gitOrFail("reset", "-q");
        c.gitOrFail("checkout", "--", ".");
        c.gitOrFail("clean", "-fdq");
        Map<String, Object> s = c.state();
        Json.arr(s, "skipped").add(map("fqn", target, "iteration", iteration, "reason", reason, "model", MODEL_USED, "at", now()));
        Json.arr(s, "log").add(map("iteration", iteration, "fqn", target, "result", "skipped", "reason", reason));
        c.save(s);
        return map("reverted", true, "clean", !c.dirty(), "skipped", target);
    }

    static Map<String, Object> recordPlan(Ctx c, String target, int iteration, String summary) throws IOException {
        Map<String, Object> s = c.state();
        Json.arr(s, "planned").add(map("fqn", target, "iteration", iteration, "summary", summary, "at", now()));
        Json.arr(s, "log").add(map("iteration", iteration, "fqn", target, "result", "planned"));
        c.save(s);
        return map("planned", target);
    }

    // ---------------------------------------------------------------- report
    @SuppressWarnings("unchecked")
    static Map<String, Object> report(Ctx c) throws IOException {
        Map<String, Object> s = c.state();
        String gitLog = c.git("log", "--oneline", s.get("baseSha") + "..HEAD");
        gitLog = gitLog == null ? "" : gitLog.trim();
        Object latest = c.latest(), base = c.baseline();
        StringBuilder md = new StringBuilder();
        md.append("# code-improve: ").append(s.get("repo")).append("\n\nRama `").append(s.get("branch")).append("`, baseline `").append(s.get("baseSha")).append("`, modo `").append(String.join(" ", (List<String>) (List<?>) Json.arr(s, "mode"))).append("`, iniciado ").append(s.get("startedAt")).append(".\n\n");
        Map<String, Object> bs = Json.obj(base, "summary"), ls = Json.obj(latest, "summary");
        Map<String, Object> bc = Json.obj(bs, "coverage"), lc = Json.obj(ls, "coverage");
        md.append("## Delta acumulado vs baseline\n\n| | Baseline | Ahora |\n|---|---|---|\n");
        md.append("| critical | ").append(Json.num(bs, "critical")).append(" | ").append(Json.num(ls, "critical")).append(" |\n");
        md.append("| warn | ").append(Json.num(bs, "warn")).append(" | ").append(Json.num(ls, "warn")).append(" |\n");
        md.append("| cobertura lineas | ").append(bc == null ? "-" : Json.num(bc, "line") + "%").append(" | ").append(lc == null ? "-" : Json.num(lc, "line") + "%").append(" |\n");
        md.append("| cobertura ramas | ").append(bc == null ? "-" : Json.num(bc, "branch") + "%").append(" | ").append(lc == null ? "-" : Json.num(lc, "branch") + "%").append(" |\n\n");
        md.append("## Iteraciones\n\n| # | Clase | Resultado | Antes -> despues | Detalle |\n|---|---|---|---|---|\n");
        List<Object> rows = new ArrayList<>();
        rows.addAll(Json.arr(s, "done")); rows.addAll(Json.arr(s, "skipped")); rows.addAll(Json.arr(s, "planned"));
        rows.sort((x, y) -> Integer.compare(Json.num(x, "iteration").intValue(), Json.num(y, "iteration").intValue()));
        for (Object r : rows) {
            String result = Json.str(r, "commit") != null ? "commit `" + Json.str(r, "commit") + "`" : Json.str(r, "reason") != null ? "skipped" : "plan";
            Map<String, Object> b = Json.obj(r, "before"), a = Json.obj(r, "after");
            String ba = b == null ? "-" : (pair("wmc", b, a) + pair("fanOut", b, a) + pair("cob.", "lineCoverage", b, a, "%")).replaceAll(", $", "");
            String detail = Json.str(r, "reason") != null ? Json.str(r, "reason") : String.valueOf(Json.str(r, "summary"));
            md.append("| ").append(Json.num(r, "iteration")).append(" | `").append(Json.str(r, "fqn")).append("` | ").append(result).append(" | ").append(ba).append(" | ").append(detail.replace("|", "/")).append(" |\n");
        }
        md.append("\n## Commits de la rama\n\n```\n").append(gitLog.isEmpty() ? "(ninguno)" : gitLog).append("\n```\n\nSiguiente paso humano: revisar la rama y abrir el MR. No se ha hecho push.\n");
        Path out = c.metrics.resolve("IMPROVE-" + OffsetDateTime.now(ZoneOffset.UTC).format(TS) + ".md");
        Files.writeString(out, md.toString());
        return map("path", out.toString(), "branch", s.get("branch"), "gitLog", gitLog.isEmpty() ? List.of() : List.of(gitLog.split("\\R")),
                "done", Json.arr(s, "done").size(), "skipped", Json.arr(s, "skipped").size(), "planned", Json.arr(s, "planned").size(),
                "critical", Json.num(bs, "critical") + "->" + Json.num(ls, "critical"), "coverageLine", (bc == null ? "-" : Json.num(bc, "line")) + "->" + (lc == null ? "-" : Json.num(lc, "line")));
    }

    // ---------------------------------------------------------------- utils
    static String now() { return OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME); }
    static Map<String, Object> map(Object... kv) { Map<String, Object> m = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]); return m; }
}
