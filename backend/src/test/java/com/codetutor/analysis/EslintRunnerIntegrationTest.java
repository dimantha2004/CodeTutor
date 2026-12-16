package com.codetutor.analysis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the real ESLint process; no database or Spring context needed. */
class EslintRunnerIntegrationTest {

    private final EslintRunner eslint = new EslintRunner("eslint");

    @Test
    void repositoryConfigurationAndDisableCommentsAreIgnored(@TempDir Path tmp) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("src"));
        Path work = Files.createDirectories(tmp.resolve("work"));
        // A repository config that would fail the run if ESLint ever loaded (executed) it.
        Files.writeString(src.resolve("eslint.config.js"), "throw new Error('repository config was executed');\n");
        Files.writeString(src.resolve("tsconfig.json"), "{ \"include\": [\"nothing-here\"] }\n");
        Files.writeString(src.resolve("save.ts"), """
                /* eslint-disable */
                export function save(write: () => void): void {
                  try {
                    write();
                  } catch (err) {
                  }
                  setTimeout('retrySave()', 1000);
                }
                """);

        List<Finding> findings = eslint.analyse(src, work);

        assertThat(findings).extracting(f -> f.ruleId() + " " + f.file() + ":" + f.startLine())
                .containsExactly("no-empty save.ts:5", "no-implied-eval save.ts:7");
    }

    @Test
    void longTestSuitesAreNotLongFunctions(@TempDir Path tmp) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("src"));
        String body = "  const x = 1;\n".repeat(61);
        Files.writeString(src.resolve("cart.spec.ts"), "describe('cart', () => {\n" + body + "});\n");
        Files.writeString(src.resolve("cart.ts"), "export function cart(): void {\n" + body + "}\n");

        assertThat(eslint.analyse(src, Files.createDirectories(tmp.resolve("work"))))
                .extracting(f -> f.ruleId() + " " + f.file()).containsExactly("max-lines-per-function cart.ts");
    }

    @Test
    void nothingToDoWithoutTypeScriptOrJavaScript(@TempDir Path tmp) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("src"));
        Files.writeString(src.resolve("App.java"), "class App {}\n");

        assertThat(eslint.analyse(src, Files.createDirectories(tmp.resolve("work")))).isEmpty();
    }
}
