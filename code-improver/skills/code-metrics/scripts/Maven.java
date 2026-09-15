import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Interaccion con Maven sin tocar el pom: modulos, version Java, classpath, tests con JaCoCo. */
final class Maven {
    private final Path root;

    Maven(Path root) { this.root = root; }

    static String mvnExecutable() {
        return System.getProperty("os.name").toLowerCase().contains("win") ? "mvn.cmd" : "mvn";
    }

    /** Modulos del reactor (recursivo). Sin <module>: un unico modulo "." */
    List<StaticAnalyzer.Module> modules() throws IOException {
        List<StaticAnalyzer.Module> out = new ArrayList<>();
        collect(root, out);
        if (out.isEmpty()) out.add(module(root, "."));
        return out;
    }

    private void collect(Path dir, List<StaticAnalyzer.Module> out) throws IOException {
        Path pom = dir.resolve("pom.xml");
        if (!Files.isRegularFile(pom)) return;
        String text = Files.readString(pom);
        Matcher m = Pattern.compile("<module>\\s*([^<]+?)\\s*</module>").matcher(text);
        boolean any = false;
        while (m.find()) {
            any = true;
            Path child = dir.resolve(m.group(1)).normalize();
            if (Files.isDirectory(child)) collect(child, out);
        }
        if (!any && Files.isDirectory(dir.resolve("src"))) out.add(module(dir, root.relativize(dir).toString().replace('\\', '/')));
        else if (!any) out.add(module(dir, root.relativize(dir).toString().replace('\\', '/')));
    }

    private StaticAnalyzer.Module module(Path dir, String name) {
        return new StaticAnalyzer.Module(name.isEmpty() ? "." : name, dir, List.of(dir.resolve("src/main/java"), dir.resolve("src/test/java")));
    }

    /** Version Java del pom raiz: java.version, maven.compiler.release/source/target o <release>. */
    String javaVersion() throws IOException {
        String text = Files.readString(root.resolve("pom.xml"));
        for (String key : List.of("java.version", "maven.compiler.release", "maven.compiler.source", "maven.compiler.target", "release")) {
            Matcher m = Pattern.compile("<" + Pattern.quote(key) + ">\\s*([^<$]+?)\\s*</" + Pattern.quote(key) + ">").matcher(text);
            if (m.find()) { String v = m.group(1).trim(); return v.startsWith("1.") ? v.substring(2) : v; }
        }
        return "25";
    }

    /** Version del plugin JaCoCo declarada en el pom raiz, o null. */
    String jacocoVersionInPom() throws IOException {
        String text = Files.readString(root.resolve("pom.xml"));
        Matcher m = Pattern.compile("jacoco-maven-plugin</artifactId>\\s*<version>\\s*([^<$]+?)\\s*</version>").matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    /** Classpath de dependencias (offline) + target/classes de cada modulo. null si falla. */
    String buildClasspath(List<StaticAnalyzer.Module> modules, Path workDir, List<String> warnings) {
        try {
            Files.createDirectories(workDir);
            Path cpFile = workDir.resolve("classpath.txt");
            Files.deleteIfExists(cpFile);
            int rc = exec(List.of(mvnExecutable(), "-q", "-B", "-o", "dependency:build-classpath",
                    "-Dmdep.outputFile=" + cpFile.toAbsolutePath(), "-Dmdep.appendOutput=true", "-Dmdep.includeScope=test"),
                    workDir.resolve("mvn-classpath.log"), 5);
            StringBuilder cp = new StringBuilder();
            Path jrt = Path.of(System.getProperty("java.home"), "lib", "jrt-fs.jar");
            if (Files.isRegularFile(jrt)) cp.append(jrt).append(java.io.File.pathSeparator);
            for (StaticAnalyzer.Module m : modules) {
                Path classes = m.dir().resolve("target/classes");
                if (Files.isDirectory(classes)) cp.append(classes.toAbsolutePath()).append(java.io.File.pathSeparator);
            }
            if (rc == 0 && Files.isRegularFile(cpFile)) {
                for (String line : Files.readAllLines(cpFile)) if (!line.isBlank()) cp.append(line.trim()).append(java.io.File.pathSeparator);
            } else {
                warnings.add("classpath auxiliar no disponible (mvn dependency:build-classpath rc=" + rc + "); DIT y fan-out solo con tipos del proyecto");
            }
            return cp.length() == 0 ? null : cp.toString();
        } catch (Exception e) {
            warnings.add("classpath auxiliar: " + e.getMessage());
            return null;
        }
    }

    /** Ejecuta la suite con el agente JaCoCo por coordenadas completas. Devuelve el rc de Maven. */
    int runTestsWithJacoco(String jacocoVersion, boolean withIt, Path workDir) throws IOException, InterruptedException {
        Files.createDirectories(workDir);
        String plugin = "org.jacoco:jacoco-maven-plugin:" + jacocoVersion;
        List<String> cmd = new ArrayList<>(List.of(mvnExecutable(), "-B", plugin + ":prepare-agent", withIt ? "verify" : "test",
                plugin + ":report", "-Dmaven.test.failure.ignore=true", "-DskipITs=" + !withIt));
        return exec(cmd, workDir.resolve("mvn-test.log"), 60);
    }

    /** jacoco.xml y directorios de informes surefire/failsafe por modulo. */
    static Path jacocoXml(StaticAnalyzer.Module m) { return m.dir().resolve("target/site/jacoco/jacoco.xml"); }
    static List<Path> surefireDirs(StaticAnalyzer.Module m) { return List.of(m.dir().resolve("target/surefire-reports"), m.dir().resolve("target/failsafe-reports")); }

    /** true si el informe existe y es mas reciente que cualquier fuente de src/. */
    static boolean isFresh(Path report, Path moduleDir) throws IOException {
        if (!Files.isRegularFile(report)) return false;
        long reportTime = Files.getLastModifiedTime(report).toMillis();
        Path src = moduleDir.resolve("src");
        if (!Files.isDirectory(src)) return true;
        try (Stream<Path> s = Files.walk(src)) {
            return s.filter(Files::isRegularFile).allMatch(p -> {
                try { return Files.getLastModifiedTime(p).toMillis() <= reportTime; } catch (IOException e) { return false; }
            });
        }
    }

    private int exec(List<String> cmd, Path log, int timeoutMinutes) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!p.waitFor(timeoutMinutes, TimeUnit.MINUTES)) { p.destroyForcibly(); return -1; }
        return p.exitValue();
    }
}
