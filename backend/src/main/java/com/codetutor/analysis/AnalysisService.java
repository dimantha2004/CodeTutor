package com.codetutor.analysis;

import com.codetutor.explain.Anonymiser;
import com.codetutor.scoring.ScoringFormula;
import com.codetutor.scoring.Severity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.stream.Collectors;

/** Analyses the source files of one commit and stores its issues and category scores (proposal 5.2-5.4). */
@Service
public class AnalysisService {

    public enum Category { READABILITY, ERROR_HANDLING, SECURITY, DESIGN, DUPLICATION }

    private static final int FRAGMENT_CONTEXT = 3;
    private static final int FRAGMENT_MAX_LINES = 30;

    private final PmdRunner pmd;
    private final EslintRunner eslint;
    private final JdbcClient db;

    public AnalysisService(PmdRunner pmd, EslintRunner eslint, JdbcClient db) {
        this.pmd = pmd;
        this.eslint = eslint;
        this.db = db;
    }

    /** Analyses srcDir as the snapshot of commit commitId. Temporary analyser files are always removed. */
    @Transactional
    public void analyse(long commitId, Path srcDir) throws IOException, InterruptedException {
        int loc = SourceFiles.countLinesOfCode(srcDir);
        Path workDir = Files.createTempDirectory("codetutor-analysis-");
        List<Finding> findings;
        try {
            findings = new ArrayList<>(pmd.analyse(srcDir, workDir));
            findings.addAll(eslint.analyse(srcDir, workDir));
        } finally {
            SourceFiles.deleteRecursively(workDir);
        }

        // Only enabled, mapped rules count (curated rule set, R1).
        Map<String, Category> mapping = db.sql("SELECT analyser, rule_id, category FROM rule_mappings WHERE enabled")
                .query((rs, n) -> Map.entry(rs.getString(1) + ":" + rs.getString(2),
                        Category.valueOf(rs.getString(3))))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        // Identities are stripped before any code is stored for the LLM (5.4, 5.7).
        Anonymiser anonymiser = db.sql("""
                        SELECT u.display_name, r.full_name FROM commits c
                        JOIN repositories r ON r.id = c.repository_id JOIN users u ON u.id = r.user_id
                        WHERE c.id = ?""")
                .param(commitId).query((rs, n) -> new Anonymiser(rs.getString(1), rs.getString(2))).single();
        Map<String, List<String>> fileLines = new HashMap<>();

        // Re-running a commit replaces its earlier results.
        db.sql("DELETE FROM issues WHERE commit_id = ?").param(commitId).update();

        Map<Category, List<Severity>> byCategory = emptyCategories();
        for (Finding f : findings) {
            Category category = mapping.get(f.analyser() + ":" + f.ruleId());
            if (category == null) continue;
            byCategory.get(category).add(f.severity());
            db.sql("""
                    INSERT INTO issues (commit_id, analyser, rule_id, category, severity,
                                        file_path, start_line, end_line, message, fragment)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(commitId, f.analyser(), f.ruleId(), category.name(), f.severity().name(),
                            f.file(), f.startLine(), f.endLine(), anonymiser.clean(f.message()),
                            anonymiser.clean(fragment(fileLines.computeIfAbsent(f.file(), p -> lines(srcDir, p)),
                                    f.startLine(), f.endLine(), category == Category.DESIGN)))
                    .update();
        }

        storeScores(commitId, byCategory, loc);
        db.sql("UPDATE commits SET status = 'ANALYSED', lines_of_code = ?, analysed_at = now() WHERE id = ?")
                .params(loc, commitId).update();
    }

    /**
     * Recomputes the scores of every analysed commit from its stored issues and lines of code, after the
     * weights, the scaling factor or the enabled rules change (docs/scoring-design.md, section 8 step 5).
     * No analyser runs. Returns the number of commits rescored.
     */
    @Transactional
    public int rescoreAll() {
        List<Map.Entry<Long, Integer>> commits = db.sql(
                        "SELECT id, lines_of_code FROM commits WHERE status = 'ANALYSED' AND lines_of_code IS NOT NULL")
                .query((rs, n) -> Map.entry(rs.getLong(1), rs.getInt(2))).list();
        for (Map.Entry<Long, Integer> commit : commits) {
            Map<Category, List<Severity>> byCategory = emptyCategories();
            // The current mapping decides, so an issue of a since-disabled rule no longer counts.
            db.sql("""
                            SELECT m.category, i.severity FROM issues i
                            JOIN rule_mappings m ON m.analyser = i.analyser AND m.rule_id = i.rule_id AND m.enabled
                            WHERE i.commit_id = ?""")
                    .param(commit.getKey())
                    .query((rs, n) -> byCategory.get(Category.valueOf(rs.getString(1)))
                            .add(Severity.valueOf(rs.getString(2))))
                    .list();
            storeScores(commit.getKey(), byCategory, commit.getValue());
        }
        return commits.size();
    }

    /**
     * The flagged lines with a few lines of context, flagged lines marked "> ", at most FRAGMENT_MAX_LINES lines.
     * Design findings (method or class size and complexity) are reported on their first line only, so they get
     * as much of the body as fits instead. Null if the lines are not in the file.
     */
    static String fragment(List<String> lines, int start, int end, boolean wholeBody) {
        if (start < 1 || start > lines.size()) return null;
        int from = Math.max(1, start - FRAGMENT_CONTEXT);
        int after = wholeBody ? FRAGMENT_MAX_LINES : FRAGMENT_CONTEXT;
        int to = Math.min(lines.size(), Math.min(Math.max(start, end) + after, from + FRAGMENT_MAX_LINES - 1));
        StringBuilder out = new StringBuilder();
        for (int i = from; i <= to; i++) {
            out.append(i >= start && i <= end ? "> " : "  ").append(lines.get(i - 1)).append('\n');
        }
        return out.toString();
    }

    /** Lines of one analysed file; empty if it is not there. Undecodable bytes become replacement characters. */
    private static List<String> lines(Path srcDir, String file) {
        Path path = srcDir.resolve(file).normalize();
        if (!path.startsWith(srcDir.normalize()) || !Files.isRegularFile(path)) return List.of();
        try {
            return new String(Files.readAllBytes(path), StandardCharsets.UTF_8).lines().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static Map<Category, List<Severity>> emptyCategories() {
        Map<Category, List<Severity>> byCategory = new EnumMap<>(Category.class);
        for (Category c : Category.values()) byCategory.put(c, new ArrayList<>());
        return byCategory;
    }

    /** Replaces the commit's category scores. With LOC 0 no score is stored (docs/scoring-design.md, section 5). */
    private void storeScores(long commitId, Map<Category, List<Severity>> byCategory, int loc) {
        db.sql("DELETE FROM category_scores WHERE commit_id = ?").param(commitId).update();
        for (Map.Entry<Category, List<Severity>> e : byCategory.entrySet()) {
            OptionalDouble score = ScoringFormula.score(e.getValue(), loc);
            if (score.isEmpty()) continue;
            db.sql("INSERT INTO category_scores (commit_id, category, score) VALUES (?, ?, ?)")
                    .params(commitId, e.getKey().name(), Math.round(score.getAsDouble() * 100) / 100.0)
                    .update();
        }
    }
}
