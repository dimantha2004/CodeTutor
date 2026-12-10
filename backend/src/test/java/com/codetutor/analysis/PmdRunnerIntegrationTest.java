package com.codetutor.analysis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the real CPD process; no database or Spring context needed. */
class PmdRunnerIntegrationTest {

    private static final String BLOCK = """
                int total = 0;
                for (int index = 0; index < prices.length; index++) {
                    if (prices[index] > 100) {
                        total += prices[index] * 2 - discount;
                    } else if (prices[index] > 50) {
                        total += prices[index] + discount * 3;
                    } else {
                        total += prices[index] - discount / 2;
                    }
                }
                System.out.println("Total: " + total + " after discount " + discount);
                return total;
            """;

    @Test
    void duplicatedBlockIsOneMajorFindingOnItsFirstCopy(@TempDir Path tmp) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("src/shop"));
        Path work = Files.createDirectories(tmp.resolve("work"));
        Files.writeString(src.resolve("Cart.java"),
                "package shop;\nclass Cart {\n    int sum(int[] prices, int discount) {\n" + BLOCK + "    }\n}\n");
        Files.writeString(src.resolve("Invoice.java"),
                "package shop;\nclass Invoice {\n    int sum(int[] prices, int discount) {\n" + BLOCK + "    }\n}\n");

        List<Finding> findings = new PmdRunner("../tools/pmd-bin-7.30.0", 100).cpd(tmp.resolve("src"), work);

        assertThat(findings).singleElement().satisfies(f -> {
            assertThat(f.ruleId()).isEqualTo("duplicate-block");
            assertThat(f.severity().name()).isEqualTo("MAJOR");
            assertThat(f.file()).isIn("shop/Cart.java", "shop/Invoice.java");
            assertThat(f.message()).contains("also at shop/");
        });
    }
}
