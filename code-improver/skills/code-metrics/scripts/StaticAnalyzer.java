import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.event.Level;

import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.LanguageVersion;
import net.sourceforge.pmd.lang.ast.Node;
import net.sourceforge.pmd.lang.java.JavaLanguageModule;
import net.sourceforge.pmd.lang.java.ast.ASTAnonymousClassDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTCompilationUnit;
import net.sourceforge.pmd.lang.java.ast.ASTDoStatement;
import net.sourceforge.pmd.lang.java.ast.ASTExecutableDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTForStatement;
import net.sourceforge.pmd.lang.java.ast.ASTForeachStatement;
import net.sourceforge.pmd.lang.java.ast.ASTIfStatement;
import net.sourceforge.pmd.lang.java.ast.ASTImportDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTMethodCall;
import net.sourceforge.pmd.lang.java.ast.ASTMethodDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTSwitchStatement;
import net.sourceforge.pmd.lang.java.ast.ASTTryStatement;
import net.sourceforge.pmd.lang.java.ast.ASTTypeDeclaration;
import net.sourceforge.pmd.lang.java.ast.ASTWhileStatement;
import net.sourceforge.pmd.lang.java.metrics.JavaMetrics;
import net.sourceforge.pmd.lang.java.rule.AbstractJavaRule;
import net.sourceforge.pmd.lang.java.types.JClassType;
import net.sourceforge.pmd.lang.metrics.Metric;
import net.sourceforge.pmd.lang.metrics.MetricsUtil;
import net.sourceforge.pmd.lang.rule.RuleSet;
import net.sourceforge.pmd.util.log.PmdReporter;

/** Metricas de metodo, clase y grafo de paquetes con PMD 7 como libreria. */
final class StaticAnalyzer {

    record Module(String name, Path dir, List<Path> srcDirs) {}

    record Result(List<Model.ClassMetrics> classes, Map<String, Set<String>> packageDeps, Map<String, int[]> packageTypes,
                  Map<String, String> packageModule, int totalLines, int parseErrors, List<String> warnings) {}

    private final Path repoRoot;
    private final List<Module> modules;
    private final List<PathMatcher> excludes = new ArrayList<>();

    // Estado compartido entre las copias de la regla que PMD crea por hilo.
    final List<Model.ClassMetrics> classes = new CopyOnWriteArrayList<>();
    final Map<String, Set<String>> pkgDeps = new ConcurrentHashMap<>();
    final Map<String, int[]> pkgTypes = new ConcurrentHashMap<>();
    final Map<String, String> pkgModule = new ConcurrentHashMap<>();
    final List<String> warnings = new CopyOnWriteArrayList<>();
    final AtomicInteger totalLines = new AtomicInteger();

    StaticAnalyzer(Path repoRoot, Config cfg, List<Module> modules) {
        this.repoRoot = repoRoot;
        this.modules = modules;
        for (String glob : cfg.list("exclude")) excludes.add(FileSystems.getDefault().getPathMatcher("glob:" + glob));
    }

    Result run(String javaVersion, String auxClasspath, boolean includeTests) throws IOException {
        PMDConfiguration pmdCfg = new PMDConfiguration();
        LanguageVersion lv = JavaLanguageModule.getInstance().getVersion(javaVersion);
        if (lv == null) { warnings.add("Version Java '" + javaVersion + "' desconocida para PMD; se usa la por defecto"); lv = JavaLanguageModule.getInstance().getDefaultVersion(); }
        pmdCfg.setDefaultLanguageVersion(lv);
        pmdCfg.setThreads(Math.max(1, Runtime.getRuntime().availableProcessors() - 1));
        pmdCfg.setIgnoreIncrementalAnalysis(true);
        if (auxClasspath != null && !auxClasspath.isBlank()) pmdCfg.prependAuxClasspath(auxClasspath);
        Reporter reporter = new Reporter(warnings);
        pmdCfg.setReporter(reporter);

        Collector.OWNER = this;
        try (PmdAnalysis pmd = PmdAnalysis.create(pmdCfg)) {
            for (Module m : modules) {
                for (Path src : m.srcDirs()) {
                    if (!includeTests && src.toString().replace('\\', '/').contains("/src/test/")) continue;
                    if (Files.isDirectory(src)) pmd.files().addDirectory(src);
                }
            }
            pmd.addRuleSet(RuleSet.forSingleRule(new Collector()));
            pmd.performAnalysis();
        }
        int errors = reporter.numErrors();
        if (errors > 0) warnings.add("PMD: " + errors + " ficheros con errores (excluidos del analisis)");
        return new Result(new ArrayList<>(classes), pkgDeps, pkgTypes, pkgModule, totalLines.get(), errors, new ArrayList<>(warnings));
    }

    private String moduleOf(Path file) {
        Module best = null;
        for (Module m : modules) if (file.startsWith(m.dir()) && (best == null || m.dir().getNameCount() > best.dir().getNameCount())) best = m;
        return best == null ? "." : best.name();
    }

    private boolean excluded(Path rel) {
        for (PathMatcher pm : excludes) if (pm.matches(rel)) return true;
        return false;
    }

    /** Reporter de PMD: errores a warnings con la causa raiz, sin ruido en consola. */
    static final class Reporter implements PmdReporter {
        private final List<String> warnings; private final AtomicInteger errors = new AtomicInteger();
        Reporter(List<String> warnings) { this.warnings = warnings; }
        @Override public boolean isLoggable(Level level) { return level.toInt() >= Level.ERROR.toInt(); }
        @Override public void logEx(Level level, String message, Object[] formatArgs, Throwable error) {
            if (level.toInt() < Level.ERROR.toInt()) return;
            errors.incrementAndGet();
            Throwable root = error; while (root != null && root.getCause() != null && root.getCause() != root) root = root.getCause();
            String msg = message == null ? "" : MessageFormat.format(message, formatArgs == null ? new Object[0] : formatArgs);
            StackTraceElement[] st = root == null ? new StackTraceElement[0] : root.getStackTrace();
            warnings.add("PMD: " + msg + (root == null ? "" : " -> " + root + (st.length > 0 ? " @ " + st[0] : "")));
        }
        @Override public int numErrors() { return errors.get(); }
    }

    /** Regla PMD sin violaciones: recoge metricas. Estatica y con constructor vacio porque PMD la clona por hilo. */
    public static final class Collector extends AbstractJavaRule {
        static volatile StaticAnalyzer OWNER;

        public Collector() {
            setLanguage(JavaLanguageModule.getInstance());
            setName("CodeMetricsCollector");
            setMessage("collect");
            setDescription("Recoge metricas; no reporta violaciones");
        }

        @Override
        public Object visit(ASTCompilationUnit cu, Object data) {
            StaticAnalyzer o = OWNER;
            Path abs = Path.of(cu.getTextDocument().getFileId().getAbsolutePath());
            Path rel = o.repoRoot.relativize(abs);
            if (o.excluded(rel)) return data;
            String relStr = rel.toString().replace('\\', '/');
            String module = o.moduleOf(abs);
            try { o.totalLines.addAndGet((int) Files.lines(abs).count()); } catch (Exception e) { o.warnings.add("No se pudo contar lineas de " + relStr); }

            String pkg = cu.getPackageName();
            Set<String> deps = o.pkgDeps.computeIfAbsent(pkg, k -> ConcurrentHashMap.newKeySet());
            o.pkgModule.putIfAbsent(pkg, module);
            for (ASTImportDeclaration imp : cu.descendants(ASTImportDeclaration.class)) {
                String p = imp.isImportOnDemand() ? imp.getImportedName() : imp.getPackageName();
                if (p != null && !p.isEmpty() && !p.equals(pkg)) deps.add(p);
            }

            for (ASTTypeDeclaration t : cu.descendants(ASTTypeDeclaration.class)) {
                if (t instanceof ASTAnonymousClassDeclaration) continue;
                if (isGenerated(t) || isApplicationClass(t)) continue;
                int[] cnt = o.pkgTypes.computeIfAbsent(pkg, k -> new int[2]);
                synchronized (cnt) { cnt[0]++; if (t.isInterface() || t.isAbstract()) cnt[1]++; }

                Model.ClassMetrics c = new Model.ClassMetrics();
                c.fqn = t.getBinaryName().replace('$', '.');
                c.binaryName = t.getBinaryName();
                c.pkg = pkg; c.module = module; c.file = relStr;
                c.kind = t.isRecord() ? "record" : t.isEnum() ? "enum" : t.isAnnotation() ? "annotation" : t.isInterface() ? "interface" : t.isAbstract() ? "abstract" : "class";
                c.beginLine = t.getBeginLine(); c.endLine = endLine(cu, t);
                c.wmc = i(JavaMetrics.WEIGHED_METHOD_COUNT, t);
                c.fanOut = i(JavaMetrics.FAN_OUT, t);
                c.tcc = d(JavaMetrics.TIGHT_CLASS_COHESION, t);
                c.woc = d(JavaMetrics.WEIGHT_OF_CLASS, t);
                c.noam = i(JavaMetrics.NUMBER_OF_ACCESSORS, t);
                c.nopa = i(JavaMetrics.NUMBER_OF_PUBLIC_FIELDS, t);
                c.atfd = i(JavaMetrics.ACCESS_TO_FOREIGN_DATA, t);
                c.loc = i(JavaMetrics.LINES_OF_CODE, t);
                c.ncss = i(JavaMetrics.NCSS, t);
                c.dit = dit(t);
                Set<String> called = new HashSet<>();
                for (ASTMethodCall mc : t.descendants(ASTMethodCall.class)) called.add(mc.getMethodName());
                int declared = t.getDeclarations(ASTMethodDeclaration.class).count();
                c.methodsCount = declared;
                c.rfc = declared + called.size();

                Map<String, Integer> seen = new HashMap<>();
                for (ASTExecutableDeclaration ex : t.getDeclarations(ASTExecutableDeclaration.class)) {
                    if (ex.getBody() == null) continue;
                    String sig = ex.getName() + "/" + ex.getArity();
                    int n = seen.merge(sig, 1, Integer::sum);
                    if (n > 1) sig = sig + "#" + n;
                    long npath;
                    try { npath = MetricsUtil.computeMetric(JavaMetrics.NPATH_COMP, ex); } catch (Exception e) { npath = -1; }
                    c.methods.add(new Model.MethodMetrics(c.fqn, ex.getName(), sig, ex.getBeginLine(), endLine(cu, ex),
                            i(JavaMetrics.CYCLO, ex), i(JavaMetrics.COGNITIVE_COMPLEXITY, ex), npath,
                            i(JavaMetrics.NCSS, ex), i(JavaMetrics.LINES_OF_CODE, ex), ex.getArity(), nesting(ex)));
                }
                o.classes.add(c);
            }
            return data;
        }

        /** Linea final real del nodo (PMD reporta solo el nombre en getEndLine). */
        private static int endLine(ASTCompilationUnit cu, Node n) {
            try { return cu.getTextDocument().lineColumnAtOffset(n.getTextRegion().getEndOffset()).getLine(); } catch (Exception e) { return n.getEndLine(); }
        }

        private static boolean isGenerated(ASTTypeDeclaration t) {
            return t.getDeclaredAnnotations().any(a -> "Generated".equals(a.getSimpleName()));
        }

        private static boolean isApplicationClass(ASTTypeDeclaration t) {
            return t.getSimpleName().endsWith("Application")
                    && t.getDeclarations(ASTMethodDeclaration.class).any(m -> "main".equals(m.getName()) && m.isStatic());
        }

        private static int dit(ASTTypeDeclaration t) {
            try {
                int depth = 0;
                JClassType sup = t.getTypeMirror().getSuperClass();
                while (sup != null && depth < 20) {
                    String name = sup.getSymbol().getBinaryName();
                    if ("java.lang.Object".equals(name) || "java.lang.Enum".equals(name) || "java.lang.Record".equals(name)) break;
                    depth++;
                    sup = sup.getSuperClass();
                }
                return depth;
            } catch (Exception e) { return -1; }
        }

        private static <N extends Node> int i(Metric<? super N, Integer> metric, N n) {
            try { return MetricsUtil.computeMetric(metric, n); } catch (Exception e) { return -1; }
        }

        private static <N extends Node> double d(Metric<? super N, Double> metric, N n) {
            try { double v = MetricsUtil.computeMetric(metric, n); return Double.isNaN(v) ? -1 : Math.round(v * 100) / 100.0; } catch (Exception e) { return -1; }
        }

        private static boolean isNesting(Node n) {
            return n instanceof ASTIfStatement || n instanceof ASTForStatement || n instanceof ASTForeachStatement
                    || n instanceof ASTWhileStatement || n instanceof ASTDoStatement || n instanceof ASTSwitchStatement
                    || n instanceof ASTTryStatement;
        }

        /** Profundidad maxima de control de flujo; un `else if` no suma nivel. */
        private static int nesting(ASTExecutableDeclaration ex) {
            int max = 0;
            for (Node n : ex.descendants()) {
                if (!isNesting(n)) continue;
                int depth = 0;
                Node cur = n;
                while (cur != null && cur != ex) {
                    Node par = cur.getParent();
                    boolean elseIf = cur instanceof ASTIfStatement && par instanceof ASTIfStatement && ((ASTIfStatement) par).getElseBranch() == cur;
                    if (isNesting(cur) && !elseIf) depth++;
                    cur = par;
                }
                max = Math.max(max, depth);
            }
            return max;
        }
    }
}
