# CodeTutor — Scoring Design

Design of the skill-scoring formula for milestone M2. The formula comes from proposal §5.3. The definitions, severity mapping, edge cases and calibration plan below settle the details §5.3 leaves open.

Implementation: `backend/src/main/java/com/codetutor/scoring/` (`ScoringFormula`, `Severity`), checked by `ScoringFormulaTest`.

## 1. What is scored

- **Each of the five skill categories** (readability, error handling, security practices, component and function design, code duplication) gets its own score.
- **Every analysed commit** gets a score in each category, from **0 to 100**. Higher is better.
- A commit's score describes the **whole codebase at that commit** (a snapshot), not only the lines that commit changed. A student's trend line is the sequence of these snapshots, so it rises as they fix issues and write cleaner code.
- Scores describe the density of detectable problems in the code, **not the student's ability** (§5.5, §6.3).

## 2. Inputs

| Input | Definition |
|---|---|
| Findings | Issues reported by PMD, CPD and ESLint for **enabled** rules in `rule_mappings` only. Findings from rules that are not mapped or not enabled are dropped before scoring (curated rule set, §1.2.2, R1). |
| Category | Taken from `rule_mappings` at analysis time and stored on the issue. |
| Severity | Minor, Major or Critical, mapped from the analyser's own severity (section 4). |
| Lines of code (LOC) | Non-blank lines in the source files that were analysed at that commit (`.java`, `.ts`, `.tsx`, `.js`, `.jsx`), stored as `commits.lines_of_code`. Files the analysers skip, such as `node_modules`, are not counted. |

## 3. Formula

For one category of one commit:

1. Give each finding its severity weight: **Minor = 1, Major = 3, Critical = 5**.
2. Add the weights: **W** = the sum of the weights of all findings in the category.
3. Issue density per 100 lines: **D = W ÷ (LOC ÷ 100)**.
4. Score: **S = max(0, 100 − k × D)**, with scaling factor **k = 10**.

```
score = max(0, 100 − 10 × (sum of weights) / (LOC / 100))
```

The score falls by 10 points for every weighted issue per 100 lines and reaches 0 when the density is 10 or more. Dividing by code size means a larger project is not penalised just for having more lines.

## 4. Severity mapping

The proposal takes severity "according to the severity degree of the analysers" (§5.3). CodeTutor runs every analyser with its own fixed configuration (§5.7), so the severity of each rule is set in that configuration. This is where severities are tuned during calibration.

| Analyser | Analyser's severity | CodeTutor severity |
|---|---|---|
| PMD | Priority 1–2 (High) | Critical (5) |
| PMD | Priority 3 (Medium) | Major (3) |
| PMD | Priority 4–5 (Low) | Minor (1) |
| ESLint | `error` | Major (3) |
| ESLint | `warn` | Minor (1) |
| CPD | No severity: one finding per duplicated block | Major (3) |

Notes:
- ESLint has only two levels, so ESLint findings are never Critical. Security rules (`no-eval`, `no-implied-eval`, `react/no-danger`) are set to `error`. Check in Sprint 3 whether this under-weights TypeScript/JavaScript security issues compared with Java.
- CPD reports a duplicated block once, with all the places it occurs. Count it as **one** finding, not one per copy, so a block copied three times is not triple-counted.

## 5. Edge cases

| Situation | Result |
|---|---|
| No findings in a category | Score 100 |
| Density of 10 or more | Score 0 (floor) |
| LOC = 0 (no supported source files at this commit) | **No score** is stored for that commit. Showing 100 would be misleading. |
| Commit analysis failed (`commits.status = FAILED`) | No scores. The trend line skips that commit. |
| Same issue in many commits | Counted again in every commit where it is still present, because each score is a snapshot. Its explanation is generated only once (cached). |
| Rounding | Stored as `numeric(5,2)`, e.g. 91.67. Shown on the dashboard as a whole number, e.g. 92. |

## 6. Worked examples

These are all checked in `ScoringFormulaTest`.

| Commit | Findings in category | W | LOC | D | Score |
|---|---|---|---|---|---|
| Proposal example (§5.3) | 4 Minor + 2 Major | 10 | 1,200 | 0.83 | **91.67** |
| Same issues, smaller code | 4 Minor + 2 Major | 10 | 300 | 3.33 | **66.67** |
| One critical issue | 1 Critical | 5 | 500 | 1.00 | **90.00** |
| Clean category | none | 0 | 800 | 0 | **100.00** |
| Very dense issues | 6 Critical | 30 | 200 | 15.0 | **0.00** (floor) |

## 7. Derived measures

- **Overall skill score** of a commit = the mean of its category scores. Used for objective O7, which compares the average score of the first and final analysed submissions.
- **Improvement** (O7) = (final overall score − first overall score) ÷ first overall score × 100%. Target: at least 15%.
- **Lecturer view**: aggregates only, built from each student's latest analysed commit per category, such as the distribution of scores and the weakest categories. It never shows individual students (§6.2).

## 8. Calibration plan (Sprint 3)

The weights (1, 3, 5) and the scaling factor (10) are starting values, not fixed (§5.3).

1. Run the pipeline on the open-source test repositories (Spring PetClinic and the RealWorld apps) and record the scores per category.
2. Check the spread. Scores should use the 0–100 range rather than all bunching near 100 or collapsing to 0.
3. If they bunch near the top, raise **k**; if most hit 0, lower it. Adjust individual weights or rule severities only when one kind of issue clearly dominates.
4. Record each change and its reason in the calibration log for the final report (§5.3).
5. After a change, **recompute stored scores** from the stored issues and `lines_of_code`. No new analysis is needed.

| Date | Change | Reason | Effect |
|---|---|---|---|
| | | | |
