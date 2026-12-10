package com.codetutor.scoring;

/** Issue severity and its scoring weight (proposal §5.3). Values match the {@code severity} database domain. */
public enum Severity {
    MINOR(1), MAJOR(3), CRITICAL(5);

    final int weight;

    Severity(int weight) {
        this.weight = weight;
    }
}
