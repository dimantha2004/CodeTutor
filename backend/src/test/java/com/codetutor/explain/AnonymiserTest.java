package com.codetutor.explain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The privacy boundary before any code is stored for, or sent to, the LLM (proposal 5.4, 5.7). */
class AnonymiserTest {

    @Test
    void stripsIdentitiesButLeavesCodeAlone() {
        Anonymiser anonymiser = new Anonymiser("Kasun Perera", "kasunp99/shop-api");
        String code = """
                /**
                 * @author Kasun Perera <kasun.perera@example.com>
                 * Copyright 2026 KP
                 */
                package com.kasunp99.shopapi;
                // see https://github.com/kasunp99/shop-api/issues/3 - ask kasun
                // KasunPerera wrote this, mail kasun99@uni.ac.lk
                String greeting = "Hello Perera!";
                class Order { void validate() { list.map((c) => c.id); } }
                """;

        String clean = anonymiser.clean(code);

        assertThat(clean).doesNotContainIgnoringCase("kasun").doesNotContainIgnoringCase("perera")
                .doesNotContain("@example.com").doesNotContain("uni.ac.lk").doesNotContain("shop-api")
                .contains(" * @author [removed]", " * Copyright [removed]", "package com.student.shopapi;",
                        "github.com/student/project/issues/3 - ask student", "[email]", "\"Hello student!\"",
                        "class Order { void validate() { list.map((c) => c.id); } }");
    }

    @Test
    void aSingleNameIsMaskedOnlyInCommentsAndStrings() {
        // "Mark" is also a word in grading code: the class must reach the LLM unchanged.
        Anonymiser anonymiser = new Anonymiser("Mark Silva", "msilva/grades");
        assertThat(anonymiser.clean("""
                  // Mark asked for this
                >     MarkService marks = new MarkService("Silva");
                  return mark;
                """)).isEqualTo("""
                  // student asked for this
                >     MarkService marks = new MarkService("student");
                  return mark;
                """);
    }

    @Test
    void shortOrEmbeddedNamesAreNotMasked() {
        // "ali" must not break "validate"/"Alignment"; names under 3 characters are never masked.
        Anonymiser a = new Anonymiser("Ali Wu", "ali/x");
        assertThat(a.clean("validate(); Alignment wu; ali.run();"))
                .isEqualTo("validate(); Alignment wu; student.run();");
    }
}
