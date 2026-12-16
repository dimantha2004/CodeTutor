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
    void angularComponentsAndTemplatesAreChecked(@TempDir Path tmp) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("src"));
        Files.writeString(src.resolve("cart.component.ts"), """
                import { Component, OnInit } from '@angular/core';

                @Component({
                  selector: 'app-cart',
                  template: `
                    @if (!(items$ | async)) { <p>Empty</p> }
                  `,
                })
                export class CartComponent implements OnInit {
                  constructor(private sanitizer: any) {}
                  async ngOnInit(): Promise<void> {}
                  html(raw: string): unknown { return this.sanitizer.bypassSecurityTrustHtml(raw); }
                }
                """);
        String branches = "@if (a) { <p>a</p> }\n".repeat(11);
        Files.writeString(src.resolve("cart.component.html"), branches);
        Files.writeString(src.resolve("index.html"), branches); // not a component template: never read

        assertThat(eslint.analyse(src, Files.createDirectories(tmp.resolve("work"))))
                .extracting(f -> f.ruleId() + " " + f.file() + ":" + f.startLine())
                .containsExactlyInAnyOrder(
                        "@angular-eslint/template/no-negated-async cart.component.ts:6",
                        "@angular-eslint/no-async-lifecycle-method cart.component.ts:11",
                        "@angular-eslint/no-empty-lifecycle-method cart.component.ts:11",
                        "no-restricted-syntax cart.component.ts:12",
                        "@angular-eslint/template/cyclomatic-complexity cart.component.html:11");
    }

    @Test
    void nothingToDoWithoutTypeScriptOrJavaScript(@TempDir Path tmp) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("src"));
        Files.writeString(src.resolve("App.java"), "class App {}\n");

        assertThat(eslint.analyse(src, Files.createDirectories(tmp.resolve("work")))).isEmpty();
    }
}
