package com.codetutor.analysis;

import com.codetutor.scoring.Severity;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tools.jackson.databind.json.JsonMapper;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs PMD and CPD as a separate JVM (proposal 5.2, 5.4) with CodeTutor's own fixed ruleset.
 * Student code is only read, never executed, and no ruleset or plugin from the repository is used (6.4).
 */
@Component
public class PmdRunner {

    private static final long TIMEOUT_MINUTES = 5;

    private final Path pmdHome;
    private final int cpdMinimumTokens;
    private final JsonMapper json = JsonMapper.builder().build();

    public PmdRunner(@Value("${codetutor.pmd.home}") String pmdHome,
                     @Value("${codetutor.cpd.minimum-tokens}") int cpdMinimumTokens) {
        this.pmdHome = Path.of(pmdHome).toAbsolutePath().normalize();
        this.cpdMinimumTokens = cpdMinimumTokens;
    }

    /**
     * Runs PMD and CPD on the Java files and CPD on the TypeScript/JavaScript files in srcDir.
     * workDir must be outside srcDir; reports and the ruleset are written there.
     */
    public List<Finding> analyse(Path srcDir, Path workDir) throws IOException, InterruptedException {
        List<Finding> findings = new ArrayList<>();
        if (SourceFiles.list(srcDir).stream().anyMatch(f -> f.endsWith(".java"))) {
            findings.addAll(check(srcDir, workDir));
            findings.addAll(cpd(srcDir, workDir));
        }
        findings.addAll(cpdScripts(srcDir, workDir));
        return findings;
    }

    List<Finding> check(Path srcDir, Path workDir) throws IOException, InterruptedException {
        Path ruleset = workDir.resolve("codetutor-ruleset.xml");
        try (InputStream in = new ClassPathResource("analysis/pmd-ruleset.xml").getInputStream()) {
            Files.copy(in, ruleset);
        }
        Path report = workDir.resolve("pmd.json");
        run(workDir, "check", "--no-cache", "--no-progress", "--no-fail-on-violation",
                "-R", ruleset.toString(), "-d", srcDir.toString(), "-f", "json", "-r", report.toString());

        PmdReport parsed = json.readValue(report.toFile(), PmdReport.class);
        if (!parsed.processingErrors().isEmpty()) {
            // A file PMD cannot parse is skipped, not fatal: the rest of the commit is still analysed.
            System.getLogger(PmdRunner.class.getName()).log(System.Logger.Level.WARNING,
                    "PMD could not process " + parsed.processingErrors().size() + " file(s)");
        }
        List<Finding> findings = new ArrayList<>();
        for (PmdFile file : parsed.files()) {
            String path = relative(srcDir, file.filename());
            for (PmdViolation v : file.violations()) {
                findings.add(new Finding("PMD", v.rule(), Finding.fromPmdPriority(v.priority()),
                        path, v.beginline(), v.endline(), v.description()));
            }
        }
        return findings;
    }

    /** Each duplicated block is one Major finding on its first copy (docs/scoring-design.md, section 4). */
    List<Finding> cpd(Path srcDir, Path workDir) throws IOException, InterruptedException {
        return cpd(srcDir, workDir, "java", "");
    }

    /**
     * CPD's TypeScript lexer reads only *.ts files, but it also tokenises JSX and plain JavaScript. So every
     * .ts/.tsx/.js/.jsx file is copied as {@code <name>.ts} and checked in one run, which also finds blocks
     * copied between JavaScript and TypeScript files.
     */
    List<Finding> cpdScripts(Path srcDir, Path workDir) throws IOException, InterruptedException {
        Path copies = workDir.resolve("cpd-scripts");
        List<String> scripts = SourceFiles.list(srcDir).stream().filter(SourceFiles::isScript).toList();
        if (scripts.isEmpty()) return List.of();
        for (String file : scripts) {
            Path copy = copies.resolve(file + ".ts");
            Files.createDirectories(copy.getParent());
            Files.copy(srcDir.resolve(file), copy);
        }
        return cpd(copies, workDir, "typescript", ".ts");
    }

    private List<Finding> cpd(Path srcDir, Path workDir, String language, String addedSuffix)
            throws IOException, InterruptedException {
        Path report = workDir.resolve("cpd-" + language + ".xml");
        java.util.function.Function<String, String> name = reported -> {
            String path = relative(srcDir, reported);
            return path.substring(0, path.length() - addedSuffix.length());
        };
        run(workDir, "cpd", "--no-fail-on-violation", "-l", language,
                "--minimum-tokens", String.valueOf(cpdMinimumTokens),
                "-d", srcDir.toString(), "-f", "xml", "-r", report.toString());

        List<Finding> findings = new ArrayList<>();
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            NodeList duplications = factory.newDocumentBuilder().parse(report.toFile())
                    .getElementsByTagName("duplication");
            for (int i = 0; i < duplications.getLength(); i++) {
                Element dup = (Element) duplications.item(i);
                NodeList files = dup.getElementsByTagName("file");
                Element first = (Element) files.item(0);
                List<String> others = new ArrayList<>();
                for (int j = 1; j < files.getLength(); j++) {
                    Element other = (Element) files.item(j);
                    others.add(name.apply(other.getAttribute("path")) + ":" + other.getAttribute("line"));
                }
                findings.add(new Finding("CPD", "duplicate-block", Severity.MAJOR,
                        name.apply(first.getAttribute("path")),
                        Integer.parseInt(first.getAttribute("line")),
                        Integer.parseInt(first.getAttribute("endline")),
                        "Duplicated block of " + dup.getAttribute("lines") + " lines, also at "
                                + String.join(", ", others)));
            }
        } catch (javax.xml.parsers.ParserConfigurationException | org.xml.sax.SAXException e) {
            throw new IOException("Unreadable CPD report", e);
        }
        return findings;
    }

    private void run(Path workDir, String... args) throws IOException, InterruptedException {
        String javaExe = ProcessHandle.current().info().command().orElse("java");
        List<String> command = new ArrayList<>(List.of(javaExe, "-Xmx512m",
                "-cp", pmdHome.resolve("conf") + java.io.File.pathSeparator + pmdHome.resolve("lib") + java.io.File.separator + "*",
                "net.sourceforge.pmd.cli.PmdCli"));
        command.addAll(List.of(args));
        Path log = workDir.resolve(args[0] + ".log");
        Process process = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new IOException("PMD " + args[0] + " timed out after " + TIMEOUT_MINUTES + " minutes");
        }
        if (process.exitValue() != 0) {
            throw new IOException("PMD " + args[0] + " failed (exit " + process.exitValue() + "): "
                    + Files.readString(log).strip());
        }
    }

    private static String relative(Path srcDir, String reported) {
        Path p = Path.of(reported);
        Path abs = p.isAbsolute() ? p : srcDir.resolve(p);
        return srcDir.relativize(abs.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PmdReport(List<PmdFile> files, List<Object> processingErrors) {
        PmdReport {
            files = files == null ? List.of() : files;
            processingErrors = processingErrors == null ? List.of() : processingErrors;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PmdFile(String filename, List<PmdViolation> violations) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PmdViolation(int beginline, int endline, String description, String rule, int priority) {
    }
}
