package com.codetutor.analysis;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Pipeline integration test: real PMD and ESLint processes, real database; rolled back afterwards. */
@SpringBootTest
@Transactional
class AnalysisServiceIntegrationTest {

    @Autowired AnalysisService analysis;
    @Autowired JdbcClient db;

    @Test
    void seededSampleJ05IsAnalysedAndScored() throws Exception {
        long commitId = insertCommit();

        analysis.analyse(commitId, Path.of(getClass().getResource("/samples/J05").toURI()));

        // Copy of seeded sample J05: its three answer-key issues, and nothing on the near miss (lines 46-48).
        List<String> issues = db.sql("""
                SELECT rule_id || ' ' || category || ' ' || severity || ' ' || file_path || ':' || start_line
                FROM issues WHERE commit_id = ? ORDER BY start_line""").param(commitId).query(String.class).list();
        assertThat(issues).containsExactly(
                "EmptyCatchBlock ERROR_HANDLING MAJOR OrderService.java:21",
                "AvoidCatchingGenericException ERROR_HANDLING MAJOR OrderService.java:29",
                "AvoidCatchingGenericException ERROR_HANDLING MAJOR OrderService.java:37");

        // 42 LOC, W = 9: density 21.4 per 100 lines, so error handling hits the floor; other categories are clean.
        Map<String, Double> scores = db.sql("SELECT category, score FROM category_scores WHERE commit_id = ?")
                .param(commitId).query((rs, n) -> Map.entry(rs.getString(1), rs.getDouble(2))).list()
                .stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        assertThat(scores).containsExactlyInAnyOrderEntriesOf(Map.of(
                "READABILITY", 100.0, "ERROR_HANDLING", 0.0, "SECURITY", 100.0,
                "DESIGN", 100.0, "DUPLICATION", 100.0));

        assertThat(db.sql("SELECT status || ' ' || lines_of_code FROM commits WHERE id = ?")
                .param(commitId).query(String.class).single()).isEqualTo("ANALYSED 42");
    }

    @Test
    void seededSampleT05IsAnalysedAndScored() throws Exception {
        long commitId = insertCommit();

        analysis.analyse(commitId, Path.of(getClass().getResource("/samples/T05").toURI()));

        // Copy of seeded sample T05: its four answer-key issues, and nothing on the near miss handleRetry.
        assertThat(db.sql("""
                SELECT rule_id || ' ' || category || ' ' || severity || ' ' || file_path || ':' || start_line
                FROM issues WHERE commit_id = ? ORDER BY start_line, rule_id""").param(commitId).query(String.class).list())
                .containsExactly(
                        "prefer-promise-reject-errors ERROR_HANDLING MAJOR CartPage.tsx:20",
                        "@typescript-eslint/no-floating-promises ERROR_HANDLING MAJOR CartPage.tsx:31",
                        "@typescript-eslint/no-floating-promises ERROR_HANDLING MAJOR CartPage.tsx:36",
                        "no-empty ERROR_HANDLING MAJOR CartPage.tsx:37");

        // 48 LOC, W = 12: density 25 per 100 lines, so error handling hits the floor.
        assertThat(db.sql("SELECT score FROM category_scores WHERE commit_id = ? AND category = 'ERROR_HANDLING'")
                .param(commitId).query(Double.class).single()).isZero();
        assertThat(db.sql("SELECT count(*) FROM category_scores WHERE commit_id = ? AND score = 100")
                .param(commitId).query(Long.class).single()).isEqualTo(4);
        assertThat(db.sql("SELECT status || ' ' || lines_of_code FROM commits WHERE id = ?")
                .param(commitId).query(String.class).single()).isEqualTo("ANALYSED 48");
    }

    private long insertCommit() {
        long userId = db.sql("INSERT INTO users (role, display_name) VALUES ('STUDENT', 'Test student') RETURNING id")
                .query(Long.class).single();
        long repoId = db.sql("""
                INSERT INTO repositories (user_id, github_repo_id, installation_id, full_name)
                VALUES (?, -1, -1, 'test/sample') RETURNING id""").param(userId).query(Long.class).single();
        return db.sql("""
                INSERT INTO commits (repository_id, sha, committed_at)
                VALUES (?, repeat('a', 40), now()) RETURNING id""").param(repoId).query(Long.class).single();
    }
}
