import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Lanza CPD (mismos jars que PMD) en un subproceso y parsea su XML. */
final class CpdRunner {

    static Model.Duplication run(Path repoRoot, List<Path> srcDirs, int minimumTokens, int totalLines, Path workDir, List<String> warnings) {
        List<String> cmd = new ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        cmd.add("-cp"); cmd.add(System.getProperty("java.class.path"));
        cmd.add("net.sourceforge.pmd.cli.PmdCli"); cmd.add("cpd");
        cmd.add("--minimum-tokens"); cmd.add(String.valueOf(minimumTokens));
        cmd.add("--language"); cmd.add("java");
        cmd.add("--format"); cmd.add("xml");
        cmd.add("--no-fail-on-violation"); cmd.add("--no-fail-on-error");
        cmd.add("--ignore-annotations");
        boolean any = false;
        for (Path s : srcDirs) if (Files.isDirectory(s)) { cmd.add("--dir"); cmd.add(s.toString()); any = true; }
        if (!any) return new Model.Duplication(0, 0, totalLines, minimumTokens, List.of());
        Path out = workDir.resolve("cpd.xml");
        try {
            Files.createDirectories(workDir);
            Process p = new ProcessBuilder(cmd).redirectOutput(out.toFile()).redirectError(workDir.resolve("cpd.err").toFile()).start();
            if (!p.waitFor(10, TimeUnit.MINUTES)) { p.destroyForcibly(); warnings.add("CPD: timeout"); return null; }
            return parse(out, repoRoot, totalLines, minimumTokens);
        } catch (Exception e) {
            warnings.add("CPD: " + e.getMessage());
            return null;
        }
    }

    private static Model.Duplication parse(Path xml, Path repoRoot, int totalLines, int minimumTokens) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var doc = f.newDocumentBuilder().parse(xml.toFile());
        NodeList dups = doc.getElementsByTagName("duplication");
        List<Model.DupBlock> blocks = new ArrayList<>();
        int duplicatedLines = 0;
        for (int i = 0; i < dups.getLength(); i++) {
            Element d = (Element) dups.item(i);
            int lines = Integer.parseInt(d.getAttribute("lines"));
            int tokens = Integer.parseInt(d.getAttribute("tokens"));
            NodeList files = d.getElementsByTagName("file");
            List<Model.DupOccurrence> occ = new ArrayList<>();
            for (int j = 0; j < files.getLength(); j++) {
                Element fe = (Element) files.item(j);
                String rel = repoRoot.relativize(Path.of(fe.getAttribute("path"))).toString().replace('\\', '/');
                int line = Integer.parseInt(fe.getAttribute("line"));
                String end = fe.getAttribute("endline");
                occ.add(new Model.DupOccurrence(rel, line, end.isEmpty() ? line + lines - 1 : Integer.parseInt(end)));
            }
            // todas las copias menos la primera cuentan como duplicadas
            duplicatedLines += lines * Math.max(0, occ.size() - 1);
            blocks.add(new Model.DupBlock(lines, tokens, occ));
        }
        blocks.sort((a, b) -> Integer.compare(b.tokens(), a.tokens()));
        double ratio = totalLines == 0 ? 0 : 100.0 * duplicatedLines / totalLines;
        return new Model.Duplication(Math.round(ratio * 100) / 100.0, duplicatedLines, totalLines, minimumTokens, blocks);
    }
}
