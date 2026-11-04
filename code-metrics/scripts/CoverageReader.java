import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Lee jacoco.xml (StAX, ficheros de 10+ MB) y los TEST-*.xml de surefire. */
final class CoverageReader {

    record MethodCov(String name, int line, Model.Coverage cov) {}

    static final class Data {
        final Map<String, Model.Coverage> byClass = new HashMap<>();        // binary name con puntos
        final Map<String, List<MethodCov>> methodsByClass = new HashMap<>();
        final Map<String, Model.Coverage> byPackage = new HashMap<>();
        Model.Coverage total = Model.Coverage.ZERO;
    }

    static Data read(Path jacocoXml) throws IOException, XMLStreamException {
        Data d = new Data();
        XMLInputFactory f = XMLInputFactory.newInstance();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try (InputStream in = Files.newInputStream(jacocoXml)) {
            XMLStreamReader r = f.createXMLStreamReader(in);
            String pkg = null, cls = null; MethodCov method = null;
            int[] c = null; // acumulador del elemento actual: L missed/covered, B, C
            String level = "report";
            while (r.hasNext()) {
                int ev = r.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    switch (r.getLocalName()) {
                        case "package" -> { pkg = r.getAttributeValue(null, "name").replace('/', '.'); level = "package"; c = new int[6]; }
                        case "class" -> { cls = r.getAttributeValue(null, "name").replace('/', '.'); level = "class"; c = new int[6]; }
                        case "method" -> { method = new MethodCov(r.getAttributeValue(null, "name"), parse(r.getAttributeValue(null, "line")), null); level = "method"; c = new int[6]; }
                        case "sourcefile" -> { level = "sourcefile"; c = null; }
                        case "counter" -> {
                            if (c == null && !"report".equals(level)) break;
                            int missed = parse(r.getAttributeValue(null, "missed")), covered = parse(r.getAttributeValue(null, "covered"));
                            String type = r.getAttributeValue(null, "type");
                            if ("report".equals(level)) { d.total = acc(d.total, type, missed, covered); break; }
                            switch (type) {
                                case "LINE" -> { c[0] = missed; c[1] = covered; }
                                case "BRANCH" -> { c[2] = missed; c[3] = covered; }
                                case "COMPLEXITY" -> { c[4] = missed; c[5] = covered; }
                                default -> { }
                            }
                        }
                        default -> { }
                    }
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    switch (r.getLocalName()) {
                        case "method" -> {
                            d.methodsByClass.computeIfAbsent(cls, k -> new ArrayList<>()).add(new MethodCov(method.name(), method.line(), cov(c)));
                            method = null; level = "class"; c = new int[6];
                        }
                        case "class" -> { d.byClass.put(cls, cov(c)); cls = null; level = "package"; c = new int[6]; }
                        case "package" -> { d.byPackage.put(pkg, cov(c)); pkg = null; level = "report"; c = null; }
                        case "sourcefile" -> { level = "package"; c = new int[6]; }
                        default -> { }
                    }
                }
            }
            r.close();
        }
        return d;
    }

    private static Model.Coverage acc(Model.Coverage t, String type, int missed, int covered) {
        return switch (type) {
            case "LINE" -> new Model.Coverage(missed, covered, t.branchesMissed(), t.branchesCovered(), t.complexityMissed(), t.complexityCovered());
            case "BRANCH" -> new Model.Coverage(t.linesMissed(), t.linesCovered(), missed, covered, t.complexityMissed(), t.complexityCovered());
            case "COMPLEXITY" -> new Model.Coverage(t.linesMissed(), t.linesCovered(), t.branchesMissed(), t.branchesCovered(), missed, covered);
            default -> t;
        };
    }

    private static Model.Coverage cov(int[] c) { return new Model.Coverage(c[0], c[1], c[2], c[3], c[4], c[5]); }
    private static int parse(String s) { return s == null || s.isEmpty() ? 0 : Integer.parseInt(s); }

    /** Suma los TEST-*.xml de surefire (y failsafe si existen). */
    static Model.TestsResult readSurefire(List<Path> reportDirs) throws IOException, XMLStreamException {
        int run = 0, failures = 0, errors = 0, skipped = 0; double time = 0; boolean any = false;
        XMLInputFactory f = XMLInputFactory.newInstance();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        for (Path dir : reportDirs) {
            if (!Files.isDirectory(dir)) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "TEST-*.xml")) {
                for (Path p : ds) {
                    try (InputStream in = Files.newInputStream(p)) {
                        XMLStreamReader r = f.createXMLStreamReader(in);
                        while (r.hasNext()) {
                            if (r.next() == XMLStreamConstants.START_ELEMENT && "testsuite".equals(r.getLocalName())) {
                                any = true;
                                run += parse(r.getAttributeValue(null, "tests"));
                                failures += parse(r.getAttributeValue(null, "failures"));
                                errors += parse(r.getAttributeValue(null, "errors"));
                                skipped += parse(r.getAttributeValue(null, "skipped"));
                                String t = r.getAttributeValue(null, "time");
                                if (t != null) time += Double.parseDouble(t.replace(',', '.'));
                                break;
                            }
                        }
                        r.close();
                    }
                }
            }
        }
        return any ? new Model.TestsResult(run, failures, errors, skipped, Math.round(time * 1000)) : null;
    }
}
