import java.util.ArrayList;
import java.util.List;

/** Tipos de datos del informe. Sin logica: solo forma. */
final class Model {
    private Model() {}

    record MethodMetrics(String classFqn, String name, String signature, int line, int endLine,
                         int cyclo, int cognitive, long npath, int ncss, int loc, int params, int nesting) {
        String id() { return classFqn + "#" + signature; }
    }

    static final class ClassMetrics {
        String fqn; String binaryName; String pkg; String module; String file; String kind;
        boolean dataClass;
        int wmc; int fanOut; double tcc; double woc; int noam; int nopa; int atfd; int loc; int ncss; int dit; int rfc; int methodsCount;
        int beginLine; int endLine;
        List<MethodMetrics> methods = new ArrayList<>();
        Coverage coverage; int churn;
        List<Finding> findings = new ArrayList<>(); String severity = "ok";
        double hotspotScore;
    }

    static final class PackageMetrics {
        String name; String module; int types; int abstractTypes; int ca; int ce;
        double instability; double abstractness; double distance;
        Coverage coverage;
        List<Finding> findings = new ArrayList<>(); String severity = "ok";
    }

    record Coverage(int linesMissed, int linesCovered, int branchesMissed, int branchesCovered,
                    int complexityMissed, int complexityCovered) {
        double line() { return ratio(linesCovered, linesMissed); }
        double branch() { return ratio(branchesCovered, branchesMissed); }
        static double ratio(int covered, int missed) { int t = covered + missed; return t == 0 ? 1.0 : (double) covered / t; }
        Coverage plus(Coverage o) {
            if (o == null) return this;
            return new Coverage(linesMissed + o.linesMissed, linesCovered + o.linesCovered, branchesMissed + o.branchesMissed,
                    branchesCovered + o.branchesCovered, complexityMissed + o.complexityMissed, complexityCovered + o.complexityCovered);
        }
        static final Coverage ZERO = new Coverage(0, 0, 0, 0, 0, 0);
    }

    record Finding(String metric, Number value, Number threshold, String severity, String suggestedAction) {}

    record TestsResult(int run, int failures, int errors, int skipped, long durationMs) {}

    record DupOccurrence(String file, int line, int endLine) {}
    record DupBlock(int lines, int tokens, List<DupOccurrence> occurrences) {}
    record Duplication(double ratio, int duplicatedLines, int totalLines, int minimumTokens, List<DupBlock> blocks) {}

    record Cycle(List<String> packages, String module) {}

    record Hotspot(int rank, String classFqn, double score, Integer missedComplexity, int wmc, Double lineCoverage, int churn,
                   List<String> reasons, String suggestedAction) {}

    static int sev(String s) { return switch (s) { case "critical" -> 2; case "warn" -> 1; default -> 0; }; }
    static String worst(String a, String b) { return sev(a) >= sev(b) ? a : b; }
}
