package com.codetutor.analysis;

import com.codetutor.scoring.ScoringFormula;
import com.codetutor.scoring.Severity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.stream.Collectors;

/** Analyses the source files of one commit and stores its issues and category scores (proposal 5.2-5.4). */
@Service
public class AnalysisService {

    public enum Category { READABILITY, ERROR_HANDLING, SECURITY, DESIGN, DUPLICATION }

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

        // Re-running a commit replaces its earlier results.
        db.sql("DELETE FROM issues WHERE commit_id = ?").param(commitId).update();
        db.sql("DELETE FROM category_scores WHERE commit_id = ?").param(commitId).update();

        Map<Category, List<Severity>> byCategory = new EnumMap<>(Category.class);
        for (Category c : Category.values()) byCategory.put(c, new ArrayList<>());
        for (Finding f : findings) {
            Category category = mapping.get(f.analyser() + ":" + f.ruleId());
            if (category == null) continue;
            byCategory.get(category).add(f.severity());
            db.sql("""
                    INSERT INTO issues (commit_id, analyser, rule_id, category, severity,
                                        file_path, start_line, end_line, message)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(commitId, f.analyser(), f.ruleId(), category.name(), f.severity().name(),
                            f.file(), f.startLine(), f.endLine(), f.message())
                    .update();
        }

        for (Map.Entry<Category, List<Severity>> e : byCategory.entrySet()) {
            OptionalDouble score = ScoringFormula.score(e.getValue(), loc);
            if (score.isEmpty()) continue; // LOC 0: no score is stored
            db.sql("INSERT INTO category_scores (commit_id, category, score) VALUES (?, ?, ?)")
                    .params(commitId, e.getKey().name(), Math.round(score.getAsDouble() * 100) / 100.0)
                    .update();
        }

        db.sql("UPDATE commits SET status = 'ANALYSED', lines_of_code = ?, analysed_at = now() WHERE id = ?")
                .params(loc, commitId).update();
    }
}
