package com.codetutor.scoring;

import static com.codetutor.scoring.Severity.CRITICAL;
import static com.codetutor.scoring.Severity.MAJOR;
import static com.codetutor.scoring.Severity.MINOR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The worked examples from docs/scoring-design.md, section 6. */
class ScoringFormulaTest {

    private static double score(List<Severity> findings, int loc) {
        return ScoringFormula.score(findings, loc).orElseThrow();
    }

    @Test
    void proposalWorkedExample() {
        var findings = List.of(MINOR, MINOR, MINOR, MINOR, MAJOR, MAJOR);
        assertEquals(91.67, score(findings, 1200), 0.01);
        assertEquals(66.67, score(findings, 300), 0.01);
    }

    @Test
    void criticalWeighsFive() {
        assertEquals(90.0, score(List.of(CRITICAL), 500), 1e-9);
    }

    @Test
    void cleanCategoryScoresFullMarks() {
        assertEquals(100.0, score(List.of(), 800), 1e-9);
    }

    @Test
    void scoreFloorsAtZero() {
        assertEquals(0.0, score(Collections.nCopies(6, CRITICAL), 200), 1e-9);
    }

    @Test
    void noCodeMeansNoScore() {
        assertTrue(ScoringFormula.score(List.of(MAJOR), 0).isEmpty());
    }
}
