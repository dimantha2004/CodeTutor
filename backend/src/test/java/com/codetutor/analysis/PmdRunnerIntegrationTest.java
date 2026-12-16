package com.codetutor.analysis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the real PMD and CPD processes; no database or Spring context needed. */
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

    @Test
    void tunedRulesSkipConventionalNamesAndAlignComplexity(@TempDir Path tmp) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("src"));
        Files.writeString(src.resolve("Dao.java"), """
                class Dao {
                    private static final String VIEWS_OWNER_CREATE_OR_UPDATE_FORM = "owners/form";
                    private final StudentEnrolmentRepository studentEnrolmentRepository = null;
                    private Long id;
                    String name(java.sql.ResultSet rs, int from, int to) throws Exception {
                        String nm = rs.getString("name");
                        String maximumLoansPerMember = "21 characters is fine";
                        String daysOverdueAfterGracePeriod = "27 characters is not";
                        return nm + maximumLoansPerMember + daysOverdueAfterGracePeriod;
                    }
                    int ten(int a1) {
                        if (a1 == 1 || a1 == 2 || a1 == 3 || a1 == 4 || a1 == 5) return 1;
                        if (a1 == 6 || a1 == 7 || a1 == 8 || a1 == 9) return 2;
                        return 0;
                    }
                }
                """);

        List<Finding> findings = new PmdRunner("../tools/pmd-bin-7.30.0", 100)
                .check(src, Files.createDirectories(tmp.resolve("work")));

        // id, rs and to are conventional, a constant or a field named after its type is not "too long",
        // and complexity 10 is below the reporting level of 11.
        assertThat(findings).extracting(f -> f.ruleId() + ":" + f.startLine())
                .containsExactlyInAnyOrder("ShortVariable:6", "LongVariable:8", "ShortVariable:11");
    }

    private static final String SCRIPT_BLOCK = """
              let total = 0;
              for (const item of items) {
                if (item.price > 100) {
                  total += item.price * 2 - discount;
                } else if (item.price > 50) {
                  total += item.price + discount * 3;
                } else {
                  total += item.price - discount / 2;
                }
              }
              console.log(`Total: ${total} after discount ${discount}`);
              return total;
            """;

    @Test
    void blockCopiedFromTsxIntoJsxIsFoundWithTheRealFileNames(@TempDir Path tmp) throws Exception {
        Path src = Files.createDirectories(tmp.resolve("src/shop"));
        Path work = Files.createDirectories(tmp.resolve("work"));
        Files.writeString(src.resolve("Cart.tsx"), "export function sum(items: Item[], discount: number) {\n"
                + SCRIPT_BLOCK + "}\nexport const Cart = () => <div>{sum([], 0)}</div>;\n");
        Files.writeString(src.resolve("Invoice.jsx"), "export function sum(items, discount) {\n"
                + SCRIPT_BLOCK + "}\n");

        List<Finding> findings = new PmdRunner("../tools/pmd-bin-7.30.0", 50).cpdScripts(tmp.resolve("src"), work);

        assertThat(findings).singleElement().satisfies(f -> {
            assertThat(f.analyser()).isEqualTo("CPD");
            assertThat(f.file()).isIn("shop/Cart.tsx", "shop/Invoice.jsx");
            assertThat(f.message()).containsAnyOf("also at shop/Cart.tsx:", "also at shop/Invoice.jsx:");
        });
    }
}
