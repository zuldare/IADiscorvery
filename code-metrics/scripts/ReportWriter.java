import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** REPORT.md para humanos. Solo items en warn/critical; lo sano vive en el JSON. */
final class ReportWriter {
    private ReportWriter() {}

    static String write(Map<String, Object> report, List<Model.ClassMetrics> classes, List<Model.PackageMetrics> packages,
                        List<Model.Cycle> cycles, List<Model.Hotspot> hotspots, Model.Duplication dup, Config cfg) {
        StringBuilder sb = new StringBuilder();
        Map<String, Object> meta = Json.obj(report, "meta");
        Map<String, Object> summary = Json.obj(report, "summary");
        sb.append("# Code metrics: ").append(Json.str(meta, "repo")).append("\n\n");
        sb.append("Commit `").append(Json.str(meta, "sha")).append("` (").append(Json.str(meta, "branch")).append("), modo `")
          .append(Json.str(meta, "mode")).append("`, ").append(Json.str(meta, "timestamp")).append(".\n\n");

        sb.append("## Resumen\n\n");
        sb.append("| Indicador | Valor |\n|---|---|\n");
        row(sb, "Clases / metodos / paquetes", Json.num(summary, "classes") + " / " + Json.num(summary, "methods") + " / " + Json.num(summary, "packages"));
        row(sb, "Hallazgos critical / warn", Json.num(summary, "critical") + " / " + Json.num(summary, "warn"));
        Map<String, Object> cov = Json.obj(summary, "coverage");
        row(sb, "Cobertura linea / rama", cov == null ? "no disponible (" + Json.str(summary, "coverageUnavailableReason") + ")" : Json.num(cov, "line") + "% / " + Json.num(cov, "branch") + "%");
        Map<String, Object> d = Json.obj(summary, "duplication");
        row(sb, "Duplicacion", d == null ? "no disponible" : Json.num(d, "ratio") + "% (" + Json.num(d, "blocks") + " bloques)");
        row(sb, "Ciclos de paquetes", String.valueOf(cycles.size()));
        row(sb, "Clases de datos (excluidas de hotspots)", String.valueOf(Json.num(summary, "dataClasses")));
        Map<String, Object> tests = Json.obj(report, "tests");
        if (tests != null) row(sb, "Tests run / fail / error / skip", Json.num(tests, "run") + " / " + Json.num(tests, "failures") + " / " + Json.num(tests, "errors") + " / " + Json.num(tests, "skipped"));

        Map<String, Object> delta = Json.obj(report, "delta");
        Map<String, Object> prev = delta == null ? null : Json.obj(delta, "previous");
        if (prev != null) {
            sb.append("\n### Delta vs ejecucion anterior (`").append(Json.str(prev, "sha")).append("`, ").append(Json.str(prev, "timestamp")).append(")\n\n");
            sb.append("critical ").append(Json.num(prev, "critical")).append(" -> ").append(Json.num(summary, "critical"))
              .append(", warn ").append(Json.num(prev, "warn")).append(" -> ").append(Json.num(summary, "warn"));
            if (Json.num(prev, "coverageLine") != null && cov != null) sb.append(", cobertura ").append(Json.num(prev, "coverageLine")).append("% -> ").append(Json.num(cov, "line")).append('%');
            sb.append(". Mejoradas ").append(Json.arr(prev, "improved").size()).append(", empeoradas ").append(Json.arr(prev, "worsened").size())
              .append(", nuevas ").append(Json.arr(prev, "added").size()).append(", eliminadas ").append(Json.arr(prev, "removed").size()).append(".\n");
        }
        List<Object> warnings = Json.arr(meta, "warnings");
        if (!warnings.isEmpty()) { sb.append("\n### Avisos\n\n"); for (Object w : warnings) sb.append("- ").append(w).append('\n'); }

        sb.append("\n## Hotspots (por donde empezar)\n\n");
        if (hotspots.isEmpty()) sb.append("Sin hotspots.\n");
        else {
            sb.append("| # | Clase | Score | Compl. no cubierta | WMC | Cob. linea | Churn | Motivos |\n|---|---|---|---|---|---|---|---|\n");
            for (Model.Hotspot h : hotspots) {
                if (h.rank() > 20) break;
                sb.append("| ").append(h.rank()).append(" | `").append(h.classFqn()).append("` | ").append(h.score()).append(" | ")
                  .append(h.missedComplexity() == null ? "-" : h.missedComplexity()).append(" | ").append(h.wmc()).append(" | ")
                  .append(h.lineCoverage() == null ? "-" : h.lineCoverage() + "%").append(" | ").append(h.churn()).append(" | ")
                  .append(String.join("; ", h.reasons())).append(" |\n");
            }
            sb.append("\n");
            for (Model.Hotspot h : hotspots) { if (h.rank() > 10) break; sb.append("- **").append(h.classFqn()).append("**: ").append(h.suggestedAction()).append('\n'); }
        }

        sb.append("\n## Diagnostico\n\n<!-- DIAGNOSTICO_PENDIENTE: el agente sustituye esta linea por su opinion sobre el top 10 de hotspots, marcada como opinion. -->\n");

        sb.append("\n## Paquetes\n\n");
        if (!cycles.isEmpty()) {
            sb.append("### Ciclos (critical)\n\n");
            for (Model.Cycle c : cycles) sb.append("- ").append(String.join(" <-> ", c.packages())).append('\n');
            sb.append('\n');
        }
        sb.append("| Paquete | Tipos | Ca | Ce | I | A | D | Cob. linea | Sev. |\n|---|---|---|---|---|---|---|---|---|\n");
        packages.stream().sorted(Comparator.comparingDouble((Model.PackageMetrics p) -> -p.distance)).forEach(p -> sb.append("| `").append(p.name).append("` | ").append(p.types).append(" | ").append(p.ca).append(" | ").append(p.ce)
                .append(" | ").append(fmt(p.instability)).append(" | ").append(fmt(p.abstractness)).append(" | ").append(fmt(p.distance))
                .append(" | ").append(p.coverage == null ? "-" : Scoring.pct(p.coverage.line()) + "%").append(" | ").append(p.severity).append(" |\n"));

        sb.append("\n## Clases con hallazgos\n\n");
        List<Model.ClassMetrics> flagged = classes.stream().filter(c -> !c.severity.equals("ok")).sorted(Comparator.comparingInt((Model.ClassMetrics c) -> -Model.sev(c.severity)).thenComparing(c -> -c.wmc)).toList();
        if (flagged.isEmpty()) sb.append("Ninguna.\n");
        else {
            sb.append("| Clase | Sev. | WMC | LOC | Fan-out | TCC | Cob. linea | Hallazgos |\n|---|---|---|---|---|---|---|---|\n");
            int n = 0;
            for (Model.ClassMetrics c : flagged) {
                if (++n > 50) { sb.append("| ... | | | | | | | ").append(flagged.size() - 50).append(" mas en latest.json |\n"); break; }
                StringBuilder f = new StringBuilder();
                for (Model.Finding x : c.findings) if (!x.severity().equals("ok")) f.append(x.metric()).append('=').append(x.value()).append(' ');
                sb.append("| `").append(c.fqn).append("` | ").append(c.severity).append(" | ").append(c.wmc).append(" | ").append(c.loc).append(" | ").append(c.fanOut)
                  .append(" | ").append(fmt(c.tcc)).append(" | ").append(c.coverage == null ? "-" : Scoring.pct(c.coverage.line()) + "%").append(" | ").append(f.toString().trim()).append(" |\n");
            }
        }

        sb.append("\n## Peores metodos\n\n");
        Scoring scoring = new Scoring(cfg);
        List<Model.MethodMetrics> methods = classes.stream().flatMap(c -> c.methods.stream()).filter(m -> !scoring.methodFindings(m).isEmpty())
                .sorted(Comparator.comparingInt(Model.MethodMetrics::cyclo).reversed()).limit(20).toList();
        if (methods.isEmpty()) sb.append("Ninguno por encima de umbral.\n");
        else {
            sb.append("| Metodo | Linea | Cyclo | Cognitiva | NPath | LOC | Params | Anidamiento |\n|---|---|---|---|---|---|---|---|\n");
            for (Model.MethodMetrics m : methods) sb.append("| `").append(m.classFqn()).append('.').append(m.signature()).append("` | ").append(m.line()).append(" | ").append(m.cyclo())
                    .append(" | ").append(m.cognitive()).append(" | ").append(m.npath()).append(" | ").append(m.loc()).append(" | ").append(m.params()).append(" | ").append(m.nesting()).append(" |\n");
        }

        sb.append("\n## Duplicacion\n\n");
        if (dup == null) sb.append("No disponible.\n");
        else if (dup.blocks().isEmpty()) sb.append("Sin bloques duplicados de >= ").append(dup.minimumTokens()).append(" tokens.\n");
        else {
            sb.append(dup.ratio()).append("% (").append(dup.duplicatedLines()).append(" de ").append(dup.totalLines()).append(" lineas). Bloques mayores:\n\n");
            int n = 0;
            for (Model.DupBlock b : dup.blocks()) {
                if (++n > 15) break;
                sb.append("- ").append(b.lines()).append(" lineas / ").append(b.tokens()).append(" tokens: ");
                for (int i = 0; i < b.occurrences().size(); i++) { Model.DupOccurrence o = b.occurrences().get(i); if (i > 0) sb.append(", "); sb.append('`').append(o.file()).append(':').append(o.line()).append('`'); }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, String k, String v) { sb.append("| ").append(k).append(" | ").append(v).append(" |\n"); }
    private static String fmt(double d) { return d < 0 ? "-" : String.format(Locale.ROOT, "%.2f", d); }
}
