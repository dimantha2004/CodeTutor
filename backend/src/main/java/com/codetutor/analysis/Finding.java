package com.codetutor.analysis;

import com.codetutor.scoring.Severity;

/** One analyser finding, before it is mapped to a skill category. File paths are relative and use '/'. */
public record Finding(String analyser, String ruleId, Severity severity,
                      String file, int startLine, int endLine, String message) {

    /** PMD priority 1-2 = Critical, 3 = Major, 4-5 = Minor (docs/scoring-design.md, section 4). */
    static Severity fromPmdPriority(int priority) {
        if (priority <= 2) return Severity.CRITICAL;
        if (priority == 3) return Severity.MAJOR;
        return Severity.MINOR;
    }
}
