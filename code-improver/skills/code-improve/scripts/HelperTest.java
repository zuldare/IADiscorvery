import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Prueba end-to-end del helper sobre una copia git del fixture de code-metrics.
 *   java <skill>/scripts/HelperTest.java
 */
public final class HelperTest {
    static int failed = 0;

    public static void main(String[] args) throws Exception {
        Path improveSkill = Path.of(System.getProperty("jdk.launcher.sourcefile")).toAbsolutePath().getParent().getParent();
        Path fixture = improveSkill.resolveSibling("code-metrics").resolve("fixtures/sample-project");
        Path repo = Files.createTempDirectory("improve-test");
        copy(fixture, repo);
        git(repo, "init", "-q", "-b", "develop");
        git(repo, "config", "user.email", "test@example.com");
        git(repo, "config", "user.name", "helper-test");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "fixture");

        Map<String, Object> init = run(improveSkill, "init", "--repo", repo.toString(), "--iterations", "3");
        check("init crea rama", String.valueOf(init.get("branch")).startsWith("feature/refactor-metrics-"), init);
        check("init fija baseline con cobertura", init.get("baselineLine") != null && init.get("error") == null, init);

        Map<String, Object> next = run(improveSkill, "next", "--repo", repo.toString());
        check("next devuelve OrderProcessor", "demo.core.OrderProcessor".equals(next.get("fqn")), next);
        check("next incluye metodos marcados", !Json.arr(next, "flaggedMethods").isEmpty(), next);

        Map<String, Object> gate0 = run(improveSkill, "gate", "--repo", repo.toString(), "--target", "demo.core.OrderProcessor");
        check("gate sin cambios falla por objetivo no mejorado", Boolean.FALSE.equals(gate0.get("passed")) && String.valueOf(gate0.get("reasons")).contains("no mejorado"), gate0);

        Path test = repo.resolve("src/test/java/demo/core/OrderProcessorTest.java");
        Files.writeString(test, Files.readString(test).replace("assertEquals(1, processor.simple())", "assertEquals(2, processor.simple())"));
        Map<String, Object> gate1 = run(improveSkill, "gate", "--repo", repo.toString(), "--target", "demo.core.OrderProcessor");
        check("gate con test roto falla por tests", Boolean.FALSE.equals(gate1.get("passed")) && String.valueOf(gate1.get("reasons")).contains("tests fallando"), gate1);
        Map<String, Object> rev = run(improveSkill, "revert", "--repo", repo.toString(), "--target", "demo.core.OrderProcessor", "--iteration", "1", "--reason", "prueba");
        check("revert deja el arbol limpio", Boolean.TRUE.equals(rev.get("clean")), rev);

        Path src = repo.resolve("src/main/java/demo/core/OrderProcessor.java");
        String code = Files.readString(src);
        for (int n = 4; n <= 10; n++) code = code.replace("        if (n == " + n + ") r += " + n + ";\n", "");
        Files.writeString(src, code);
        Map<String, Object> gate2 = run(improveSkill, "gate", "--repo", repo.toString(), "--target", "demo.core.OrderProcessor");
        check("gate con mejora pasa", Boolean.TRUE.equals(gate2.get("passed")), gate2);
        Map<String, Object> commit = run(improveSkill, "commit", "--repo", repo.toString(), "--target", "demo.core.OrderProcessor", "--iteration", "2", "--summary", "reducir complex a 3 ramas");
        check("commit crea commit", commit.get("commit") != null && String.valueOf(commit.get("message")).contains("refactor(core): OrderProcessor"), commit);
        check("commit no arrastra target/ ni .metrics/", Json.arr(commit, "files").stream().noneMatch(f -> String.valueOf(f).contains("target/") || String.valueOf(f).contains(".metrics")), commit);
        check("commit solo toca src/", Json.arr(commit, "files").stream().allMatch(f -> String.valueOf(f).startsWith("src/")), commit);
        String promptText = runText(improveSkill, "prompt", "--repo", repo.toString(), "--mode", "dry-run");
        check("prompt genera texto con la clase y el modo", promptText.contains("demo.util.Helper") && promptText.contains("MODO DRY-RUN"), Map.of("prompt", promptText.length() > 400 ? promptText.substring(0, 400) : promptText));
        String log = git(repo, "log", "--oneline");
        check("git log tiene 2 commits", log.lines().count() == 2, Map.of("log", log));

        Files.writeString(repo.resolve("pom.xml"), Files.readString(repo.resolve("pom.xml")).replace("</project>", "<!-- x --></project>"));
        Map<String, Object> bad = run(improveSkill, "commit", "--repo", repo.toString(), "--target", "demo.util.Helper", "--iteration", "3", "--summary", "x");
        check("commit rechaza pom.xml", String.valueOf(bad.get("error")).contains("prohibidos"), bad);
        run(improveSkill, "revert", "--repo", repo.toString(), "--target", "demo.util.Helper", "--iteration", "3", "--reason", "pom tocado");

        Map<String, Object> next2 = run(improveSkill, "next", "--repo", repo.toString());
        check("next excluye hechos y descartados", !"demo.core.OrderProcessor".equals(next2.get("fqn")) && !"demo.util.Helper".equals(next2.get("fqn")), next2);

        Map<String, Object> report = run(improveSkill, "report", "--repo", repo.toString());
        check("report escribe IMPROVE md", report.get("path") != null && Files.isRegularFile(Path.of(String.valueOf(report.get("path")))), report);

        System.out.println(failed == 0 ? "HELPER OK (" + repo + ")" : "HELPER FALLIDO: " + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    static void check(String name, boolean ok, Object ctx) {
        System.out.println((ok ? "OK   " : "FAIL ") + name);
        if (!ok) { failed++; System.out.println("     " + Json.write(ctx).replace("\n", "\n     ")); }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> run(Path skill, String... args) throws Exception {
        String[] cmd = new String[args.length + 2];
        cmd[0] = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        cmd[1] = skill.resolve("scripts/Improve.java").toString();
        System.arraycopy(args, 0, cmd, 2, args.length);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(false).start();
        String out = new String(p.getInputStream().readAllBytes());
        String err = new String(p.getErrorStream().readAllBytes());
        p.waitFor();
        int start = out.indexOf('{');
        if (start < 0) return Map.of("error", "sin JSON", "stdout", out, "stderr", err);
        return (Map<String, Object>) Json.parse(out.substring(start));
    }

    static String runText(Path skill, String... args) throws Exception {
        String[] cmd = new String[args.length + 2];
        cmd[0] = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        cmd[1] = skill.resolve("scripts/Improve.java").toString();
        System.arraycopy(args, 0, cmd, 2, args.length);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(false).start();
        String out = new String(p.getInputStream().readAllBytes());
        p.getErrorStream().readAllBytes(); p.waitFor();
        return out;
    }

    static String git(Path repo, String... args) throws Exception {
        String[] cmd = new String[args.length + 1]; cmd[0] = "git"; System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(repo.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes()); p.waitFor();
        return out;
    }

    static void copy(Path from, Path to) throws IOException {
        try (var s = Files.walk(from)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Path rel = from.relativize(p);
                if (rel.toString().startsWith(".metrics") || rel.toString().startsWith("target")) continue;
                Path t = to.resolve(rel);
                if (Files.isDirectory(p)) Files.createDirectories(t); else Files.copy(p, t);
            }
        }
    }
}
