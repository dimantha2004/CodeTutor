package com.codetutor.scoring;

import java.util.Collection;
import java.util.OptionalDouble;

/** Category score for one commit: max(0, 100 − k × weighted issues per 100 lines). See docs/scoring-design.md. */
public final class ScoringFormula {

    /** Calibration knob (proposal §5.3): points lost per weighted issue per 100 lines. Tuned in Sprint 3. */
    static final double SCALE = 10;

    private ScoringFormula() {
    }

    /** Empty when the commit has no analysable code: no score is better than a misleading 100. */
    public static OptionalDouble score(Collection<Severity> findings, int linesOfCode) {
        if (linesOfCode <= 0) {
            return OptionalDouble.empty();
        }
        int weighted = findings.stream().mapToInt(s -> s.weight).sum();
        double density = weighted / (linesOfCode / 100.0);
        return OptionalDouble.of(Math.max(0, 100 - SCALE * density));
    }
}
