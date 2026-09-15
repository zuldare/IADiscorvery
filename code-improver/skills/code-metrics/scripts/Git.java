import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Consultas git de solo lectura: sha, rama, churn, ficheros cambiados. */
final class Git {
    private final Path root;      // raiz del repo git (para relativizar rutas)
    private final Path cwd;

    Git(Path cwd) {
        this.cwd = cwd;
        String top = run("rev-parse", "--show-toplevel");
        this.root = top == null ? cwd : Path.of(top.trim());
    }

    Path root() { return root; }
    boolean available() { return run("rev-parse", "--git-dir") != null; }
    String sha() { String s = run("rev-parse", "--short", "HEAD"); return s == null ? "nogit" : s.trim(); }
    String branch() { String s = run("rev-parse", "--abbrev-ref", "HEAD"); return s == null ? null : s.trim(); }

    /** Commits por fichero en la ventana [fecha HEAD - dias, HEAD]. Claves: ruta relativa a la raiz git con '/'. */
    Map<String, Integer> churn(int days, List<String> warnings) {
        Map<String, Integer> m = new HashMap<>();
        String head = run("log", "-1", "--format=%cI");
        if (head == null) return m;
        String since = OffsetDateTime.parse(head.trim()).minusDays(days).toString();
        String out = run("log", "--since=" + since, "--name-only", "--pretty=format:", "--", ".");
        if (out == null) return m;
        for (String line : out.split("\\R")) if (!line.isBlank()) m.merge(line.trim(), 1, Integer::sum);
        if (m.isEmpty()) warnings.add("churn: 0 commits en los ultimos " + days + " dias desde el HEAD (" + head.trim() + "); factor churn = 1");
        return m;
    }

    /** Primera referencia existente de la lista de candidatas. */
    String resolveBase(List<String> candidates) {
        for (String c : candidates) if (run("rev-parse", "--verify", "--quiet", c) != null) return c;
        return null;
    }

    /** Ficheros .java cambiados entre base y el arbol de trabajo (incluye no commiteados). */
    Set<String> changedFiles(String base) {
        Set<String> s = new HashSet<>();
        String out = run("diff", "--name-only", base, "--", ".");
        if (out != null) for (String l : out.split("\\R")) if (l.endsWith(".java")) s.add(l.trim());
        String untracked = run("ls-files", "--others", "--exclude-standard");
        if (untracked != null) for (String l : untracked.split("\\R")) if (l.endsWith(".java")) s.add(l.trim());
        return s;
    }

    /** Ruta relativa a la raiz git de un fichero dado como relativo al repoRoot analizado. */
    String toGitPath(Path repoRoot, String relToRepo) {
        return root.relativize(repoRoot.resolve(relToRepo).toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    /** Anade `.metrics/` a .git/info/exclude si no esta. Sin huella en el repo versionado. */
    void excludeMetricsDir(List<String> warnings) {
        try {
            String gitDir = run("rev-parse", "--git-common-dir");
            if (gitDir == null) return;
            Path info = cwd.resolve(gitDir.trim()).normalize().resolve("info");
            Files.createDirectories(info);
            Path exclude = info.resolve("exclude");
            String content = Files.exists(exclude) ? Files.readString(exclude) : "";
            if (!content.lines().anyMatch(l -> l.trim().equals(".metrics/") || l.trim().equals(".metrics"))) {
                Files.writeString(exclude, content + (content.endsWith("\n") || content.isEmpty() ? "" : "\n") + ".metrics/\n");
            }
        } catch (IOException e) { warnings.add("No se pudo actualizar .git/info/exclude: " + e.getMessage()); }
    }

    private String run(String... args) {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git"; System.arraycopy(args, 0, cmd, 1, args.length);
        try {
            Process p = new ProcessBuilder(cmd).directory(cwd.toFile()).redirectErrorStream(false).start();
            byte[] out = p.getInputStream().readAllBytes();
            p.getErrorStream().readAllBytes();
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
            return p.exitValue() == 0 ? new String(out, StandardCharsets.UTF_8) : null;
        } catch (Exception e) { return null; }
    }
}
