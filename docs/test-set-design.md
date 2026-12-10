# CodeTutor — Seeded Test Set Design

Design of the seeded test set for milestone M2. It is used to measure objective **O3**: at least 80% detection precision (proposal §5.6, Table 8). It also answers **RQ1** and drives the rule tuning in Sprint 3 (R1).

A *seeded test set* is code into which known issues have been deliberately inserted, so detection can be measured (proposal Glossary).

- **Files:** `testset/` holds the samples and `testset/ground-truth.csv` holds the answers.
- **Status:** design complete. Two worked example samples are in place (J05, T05); the rest are written in weeks 7–10.

## 1. What it measures

| Measure | Definition | Target |
|---|---|---|
| **Precision** | Findings that are real issues ÷ all findings reported by enabled rules | ≥ 80% overall (O3) |
| **Recall** | Ground-truth issues found ÷ all ground-truth issues | Reported for completeness |
| **Per-category precision** | Precision within each of the five skill categories | Used to fix or drop weak rules (R1) |

Results are also reported per language (Java vs TypeScript/JavaScript) and with a 95% confidence interval. With about 150 findings, a measured 80% is accurate to roughly ±6 percentage points.

## 2. Composition: 50 samples

The proposal fixes **25 Java/Spring Boot + 25 TypeScript/JavaScript** samples (Table 3, Table 8). Each language follows the same plan:

| Sample IDs | Target category | Seeded samples | Hold-out sample |
|---|---|---|---|
| J01–J04 / T01–T04 | Readability | 4 | J04 / T04 |
| J05–J08 / T05–T08 | Error handling | 4 | J08 / T08 |
| J09–J12 / T09–T12 | Security practices | 4 | J12 / T12 |
| J13–J16 / T13–T16 | Component and function design | 4 | J16 / T16 |
| J17–J20 / T17–T20 | Code duplication | 4 | J20 / T20 |
| J21–J25 / T21–T25 | **Clean controls** (all categories) | 5 | – |

- **Seeded samples (40):** each focuses on one category and holds **2–4 seeded issues**. That gives about 120–160 issues in total.
- **Clean controls (10):** realistic code with **no real issues**, but full of *near misses*: code that looks like an issue and isn't, such as a catch block that logs and rethrows, or a loop counter `i`. These exist to catch false positives, which is what precision measures.
- **Frameworks for TypeScript/JavaScript:** in each category, 2 React samples and 2 Angular samples. React-only rules (`react/no-danger`, `react/no-multi-comp`) go in the React ones. At least 3 TypeScript/JavaScript samples are plain JavaScript (`.js` / `.jsx`).
- **Java samples:** written as Spring Boot classes students actually write: controllers, services, repositories, entities and DTOs (data-transfer classes).

## 3. Rule coverage

Every enabled rule in the starting mapping (proposal App. B; `rule_mappings` in the database) is seeded **at least twice** in its language. Java uses 12 enabled rules and TypeScript/JavaScript 14 (CPD counts in both), so 26 × 2 = at least 52 issues. The remaining seeded issues are free variations, such as the same mistake written in a different way.

| Category | Java (PMD / CPD) | TypeScript/JavaScript (ESLint / CPD) |
|---|---|---|
| Readability | ShortVariable, LongVariable, AvoidDeeplyNestedIfStmts | camelcase, no-nested-ternary |
| Error handling | EmptyCatchBlock, AvoidCatchingGenericException (also covers NullPointerException in PMD 7.30; AvoidCatchingNPE disabled by V2) | no-empty, @typescript-eslint/no-floating-promises, prefer-promise-reject-errors |
| Security | HardCodedCryptoKey, InsecureCryptoIv | no-eval, no-implied-eval, react/no-danger |
| Design | CyclomaticComplexity, GodClass, ExcessiveParameterList, TooManyMethods | complexity, max-params, max-lines-per-function, react/no-multi-comp |
| Duplication | CPD duplicate block | CPD duplicate block, no-duplicate-imports |

## 4. Authoring rules

1. **Synthetic only.** Every sample is written from scratch. No real student code is used (proposal §5.7: synthetic and open-source code only), and nothing is copied from the test repositories.
2. **Realistic.** 30–150 lines per file, written in the style of a student project, with a sample spread over two files where the issue needs it (duplication).
3. **No hints in the code.** No `// BUG` or `// seeded` comments. Answers live only in `ground-truth.csv`, so neither the pipeline nor the LLM can see them.
4. **Must parse.** Java samples must be valid syntax, so PMD can build its syntax tree. TypeScript samples must **type-check on their own** (declare their own types and helper functions), because `@typescript-eslint/no-floating-promises` needs type information. If a promise's type is unknown, it silently reports nothing. `testset/ts/` gets a `tsconfig.json` and React/Angular type packages in Sprint 2.
5. **Conventional short names are not issues.** `i`/`j` as loop counters, `e`/`ex` as catch parameters, `id`, and `x`/`y` for coordinates are normal style. If a rule flags them, that counts as a **false positive**, and it is the evidence for tuning `ShortVariable` in Sprint 3.
6. **Include one near miss per seeded sample where possible**, e.g. a correctly handled catch block next to an empty one. See `cancelOrder` in J05 and `handleRetry` in T05.

## 5. Ground truth format

`testset/ground-truth.csv` has one row per real issue:

| Column | Meaning |
|---|---|
| `issue_id` | `<sample>-<n>`, e.g. `J05-2` |
| `sample_id`, `split` | Sample, and `tuning` or `holdout` (section 7) |
| `language`, `framework` | `java` / `typescript` / `javascript`; `spring-boot` / `react` / `angular` / `none` |
| `file` | Path relative to `testset/` |
| `start_line`, `end_line` | The lines the issue covers. A finding anywhere in this range matches it. |
| `category` | One of the five skill categories, using the database names |
| `expected_rule` | The rule expected to catch it. This is documentation only: matching is by category and location, because RQ1 asks whether the problem is detected, not which rule detects it. |
| `origin` | `seeded`, or `found` for a real issue discovered later (section 6) |
| `note` | What is wrong, in one line |

Special cases:
- **Class-level issues** (GodClass, TooManyMethods): the range covers the whole class declaration.
- **Duplication** (CPD): one row per *pair* of copies, with the range on the first copy. A CPD finding matches if it reports that pair.
- **Clean controls** have no rows: any finding in them is a false positive.

## 6. Matching and scoring rules

These are fixed **before** the pipeline is first run, so the result can't be argued afterwards.

- **True positive (TP):** a finding whose file and category match a ground-truth issue and whose line falls within its range.
- **Duplicate:** a second finding on an issue already matched. It still counts as a TP, because it is a real issue, but the number of duplicates is reported separately. Recall counts each ground-truth issue once.
- **False positive (FP):** any other finding from an enabled rule. A finding with the right location but the **wrong category** is an FP, because the skill mapping is part of what is tested.
- **False negative (FN):** a ground-truth issue that no finding matches.
- **Adjudication:** a finding not in the ground truth may point at a real issue that was missed while writing the sample. It is reviewed against the rule's documentation. If it is genuinely a problem, it is added to the CSV with `origin = found` and the reason. The number of such additions is reported, so the edits are visible.

```
precision = TP / (TP + FP)
recall    = matched ground-truth issues / all ground-truth issues
```

## 7. Tuning vs hold-out

The proposal uses the same set both to **tune** the rules (Sprint 3, R1) and to **measure** precision (weeks 15–16). Measuring on the data you tuned against flatters the result, so:

- **Hold-out:** 10 samples, the last seeded sample of each category in each language (J04, J08, J12, J16, J20, T04, T08, T12, T16, T20). They are never looked at during tuning.
- **Tuning set:** the other 40 samples, used freely in Sprint 3.
- **Final report:** precision on all 50 samples (the O3 figure) **and** on the hold-out alone. A large gap would show the rules were over-fitted.

This split is an addition to the proposal; the total stays at 50.

## 8. Schedule

| When | What | Milestone |
|---|---|---|
| Weeks 3–4 (now) | This design, plus examples J05 and T05 | M2 |
| Weeks 7–8 (Sprint 2) | `tsconfig.json` and type packages for `testset/ts/`; write about 20 samples | – |
| Weeks 9–10 (Sprint 3) | Write the remaining samples; run the pipeline on the tuning set; tune rules; adjudicate | M4: set complete |
| Before weeks 15–16 | Freeze the set with git tag `testset-v1`; no edits after this | – |
| Weeks 15–16 | Final precision run on all 50 samples and on the hold-out | M7 |

## 9. Worked examples

**J05 — Java, Spring Boot service, error handling** (`testset/java/J05-error-handling/OrderService.java`):

| Issue | Lines | Expected rule | What is wrong |
|---|---|---|---|
| J05-1 | 21–22 | EmptyCatchBlock | A payment failure is caught and silently ignored |
| J05-2 | 29–31 | AvoidCatchingGenericException | Catches `Exception` and returns `null`, so the real cause is lost |
| J05-3 | 37–39 | AvoidCatchingGenericException | Catches `NullPointerException` instead of checking for null |
| near miss | 46–48 | – | `cancelOrder` wraps and rethrows with context: correct, must not be flagged |

**T05 — TypeScript, React component, error handling** (`testset/ts/T05-error-handling/CartPage.tsx`):

| Issue | Lines | Expected rule | What is wrong |
|---|---|---|---|
| T05-1 | 20 | prefer-promise-reject-errors | Rejects with a string instead of an `Error` |
| T05-2 | 31 | @typescript-eslint/no-floating-promises | The `fetchCart()` promise has no rejection handling |
| T05-3 | 36 | @typescript-eslint/no-floating-promises | `saveCart` is not awaited, so the `try/catch` can't catch its failure |
| T05-4 | 37–38 | no-empty | Empty catch block |
| near miss | 41–48 | – | `handleRetry` awaits and handles its errors; `void handleRetry()` is a deliberate fire-and-forget call |

## 10. Results table (filled in weeks 15–16)

| Scope | Findings | TP | FP | Precision (95% CI) | Ground-truth issues | Recall |
|---|---|---|---|---|---|---|
| All 50 samples | | | | | | |
| Hold-out (10) | | | | | | |
| Java | | | | | | |
| TypeScript/JavaScript | | | | | | |
| Readability | | | | | | |
| Error handling | | | | | | |
| Security | | | | | | |
| Design | | | | | | |
| Duplication | | | | | | |
