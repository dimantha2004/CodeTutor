package com.codetutor.analysis;

import com.codetutor.scoring.Severity;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs ESLint as a separate Node.js process (proposal 5.2, 5.4) with CodeTutor's own fixed configuration in
 * {@code backend/eslint}. Student code is only parsed, never executed. The repository's ESLint config, tsconfig
 * and inline {@code eslint-disable} comments are all ignored (6.4).
 */
@Component
public class EslintRunner {

    private static final long TIMEOUT_MINUTES = 5;

    private final Path home;
    private final JsonMapper json = JsonMapper.builder().build();

    public EslintRunner(@Value("${codetutor.eslint.home}") String home) {
        this.home = Path.of(home).toAbsolutePath().normalize();
    }

    /** Runs ESLint on the TypeScript/JavaScript files and Angular templates in srcDir. workDir must be outside srcDir. */
    public List<Finding> analyse(Path srcDir, Path workDir) throws IOException, InterruptedException {
        if (SourceFiles.list(srcDir).stream().noneMatch(SourceFiles::isScript)) return List.of();
        Path root = srcDir.toRealPath();

        // Type information (needed by no-floating-promises) comes from this tsconfig, not the repository's.
        // ponytail: no library type packages, so promises from imported libraries are typed "any" and missed.
        Path tsconfig = workDir.resolve("tsconfig.json");
        Files.writeString(tsconfig, """
                {"compilerOptions": {"allowJs": true, "jsx": "preserve", "target": "es2022", "module": "esnext",
                  "moduleResolution": "bundler", "lib": ["es2023", "dom"], "strict": true, "noEmit": true,
                  "skipLibCheck": true, "types": [], "experimentalDecorators": true},
                 "include": [%s]}""".formatted(json.writeValueAsString(root.toString().replace('\\', '/') + "/**/*")));

        Path report = workDir.resolve("eslint.json");
        Path log = workDir.resolve("eslint.log");
        ProcessBuilder builder = new ProcessBuilder("node", "--max-old-space-size=2048",
                home.resolve("node_modules/eslint/bin/eslint.js").toString(),
                "--config", home.resolve("eslint.config.js").toString(),
                "--format", "json", "--output-file", report.toString(), ".")
                .directory(root.toFile()) // file patterns in the config are matched from here
                .redirectErrorStream(true)
                .redirectOutput(log.toFile());
        builder.environment().put("CODETUTOR_TSCONFIG", tsconfig.toString());
        Process process = builder.start();
        if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new IOException("ESLint timed out after " + TIMEOUT_MINUTES + " minutes");
        }
        if (process.exitValue() > 1) { // 1 only means issues were found
            throw new IOException("ESLint failed (exit " + process.exitValue() + "): " + Files.readString(log).strip());
        }

        List<Finding> findings = new ArrayList<>();
        int unparsable = 0;
        for (EslintFile file : json.readValue(report.toFile(), EslintFile[].class)) {
            String path = root.relativize(Path.of(file.filePath()).toRealPath()).toString().replace('\\', '/');
            for (EslintMessage m : file.messages()) {
                if (Boolean.TRUE.equals(m.fatal())) { // a file ESLint cannot parse is skipped, as with PMD
                    unparsable++;
                    continue;
                }
                if (m.ruleId() == null) continue; // a notice, e.g. that an eslint-disable comment was ignored
                findings.add(new Finding("ESLINT", m.ruleId(), m.severity() == 2 ? Severity.MAJOR : Severity.MINOR,
                        path, m.line(), m.endLine() == null ? m.line() : m.endLine(), m.message()));
            }
        }
        if (unparsable > 0) {
            System.getLogger(EslintRunner.class.getName()).log(System.Logger.Level.WARNING,
                    "ESLint could not parse " + unparsable + " file(s)");
        }
        return findings;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EslintFile(String filePath, List<EslintMessage> messages) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EslintMessage(String ruleId, int severity, int line, Integer endLine, String message, Boolean fatal) {
    }
}
