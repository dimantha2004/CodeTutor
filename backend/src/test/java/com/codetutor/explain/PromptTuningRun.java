package com.codetutor.explain;

import com.codetutor.analysis.AnalysisService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Prompt tuning (plan Step 6): analyses the tuning and clean-control samples of the seeded test set, explains every
 * finding through the real LLM and writes all of it to docs/prompt-tuning/LABEL.md for review. Hold-out samples
 * are left out so the final evaluation stays unbiased. Everything is rolled back afterwards.
 * Not part of the normal suite (the name does not end in Test). Needs LLM_API_KEY; run with
 * {@code PROMPT_LABEL=v1 ./mvnw test -Dtest=PromptTuningRun}.
 */
@SpringBootTest
@Transactional
class PromptTuningRun {

    @Autowired AnalysisService analysis;
    @Autowired ExplanationWorker worker;
    @Autowired JdbcClient db;

    record GroundTruth(String sampleId, String split, String file, int start, int end, String id, String note) {
    }

    record Row(String sample, String analyser, String ruleId, String category, String severity, String file,
               int startLine, int endLine, String fragment, String whatIsWrong, String whyItMatters,
               String howToAvoid, String model) {
    }

    @Test
    void explainSeededSamples() throws Exception {
        Path testset = Path.of("..", "testset").toAbsolutePath().normalize();
        List<GroundTruth> truth = Files.readAllLines(testset.resolve("ground-truth.csv")).stream().skip(1)
                .map(l -> l.split(",", 12))
                .map(f -> new GroundTruth(f[1], f[2], f[5], Integer.parseInt(f[6]), Integer.parseInt(f[7]), f[0],
                        f[11].replaceAll("^\"|\"$", "")))
                .toList();

        long userId = db.sql("INSERT INTO users (role, display_name) VALUES ('STUDENT', 'Tuning student') RETURNING id")
                .query(Long.class).single();
        long repoId = db.sql("""
                INSERT INTO repositories (user_id, github_repo_id, installation_id, full_name)
                VALUES (?, -2, -1, 'tuning/testset') RETURNING id""").param(userId).query(Long.class).single();

        List<Path> samples;
        try (Stream<Path> java = Files.list(testset.resolve("java")); Stream<Path> ts = Files.list(testset.resolve("ts"))) {
            samples = Stream.concat(java, ts).filter(Files::isDirectory)
                    .filter(d -> d.getFileName().toString().matches("[JT]\\d\\d-.*"))
                    .filter(d -> truth.stream().noneMatch(t -> t.sampleId().equals(sampleId(d)) && t.split().equals("holdout")))
                    .sorted().toList();
        }
        int n = 0;
        for (Path sample : samples) {
            long commitId = db.sql("""
                    INSERT INTO commits (repository_id, sha, committed_at) VALUES (?, ?, now()) RETURNING id""")
                    .params(repoId, String.format("%040d", n++)).query(Long.class).single();
            analysis.analyse(commitId, sample);
        }

        // Explain until done, at the worker's own pace (one call per run, a run every 15 s); on rate limits wait
        // longer and try again.
        long callsBefore = count("SELECT count(*) FROM explanations");
        for (int idle = 0; idle < 20 && pending(repoId) > 0; ) {
            long before = pending(repoId);
            worker.explainPending();
            if (pending(repoId) == before) idle++;
            Thread.sleep(pending(repoId) == before ? 30_000 : 15_000);
        }

        List<Row> rows = db.sql("""
                SELECT c.sha, i.analyser, i.rule_id, i.category, i.severity, i.file_path, i.start_line, i.end_line,
                       i.fragment, e.what_is_wrong, e.why_it_matters, e.how_to_avoid, e.model
                FROM issues i JOIN commits c ON c.id = i.commit_id LEFT JOIN explanations e ON e.id = i.explanation_id
                WHERE c.repository_id = ? ORDER BY c.sha, i.file_path, i.start_line, i.rule_id""")
                .param(repoId)
                .query((rs, r) -> new Row(sampleId(samples.get(Integer.parseInt(rs.getString(1)))), rs.getString(2),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7), rs.getInt(8),
                        rs.getString(9), rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13)))
                .list();

        StringBuilder md = new StringBuilder("# Prompt tuning run: " + label() + "\n\n");
        long explained = rows.stream().filter(r -> r.whatIsWrong() != null).count();
        md.append("- Samples: ").append(samples.size()).append(" (tuning + clean controls; hold-out left out)\n")
                .append("- Findings: ").append(rows.size()).append(", explained: ").append(explained)
                .append(", LLM calls: ").append(count("SELECT count(*) FROM explanations") - callsBefore).append("\n")
                .append("- Mean words per explanation: ").append(String.format("%.0f", rows.stream()
                        .filter(r -> r.whatIsWrong() != null)
                        .mapToInt(r -> words(r.whatIsWrong()) + words(r.whyItMatters()) + words(r.howToAvoid()))
                        .average().orElse(0))).append("\n\n### System prompt\n\n```\n")
                .append(LlmClient.SYSTEM_PROMPT).append("\n```\n");
        for (Row r : rows) {
            List<String> matches = new ArrayList<>();
            for (GroundTruth t : truth) {
                if (t.sampleId().equals(r.sample()) && t.file().endsWith("/" + r.file())
                        && r.startLine() <= t.end() + 2 && r.endLine() >= t.start() - 2) {
                    matches.add(t.id() + ": " + t.note());
                }
            }
            md.append("\n---\n\n## ").append(r.sample()).append(" · ").append(r.analyser()).append(' ')
                    .append(r.ruleId()).append(" · ").append(r.category()).append(" · ").append(r.severity())
                    .append(" · ").append(r.file()).append(':').append(r.startLine()).append("\n\n")
                    .append("Ground truth: ").append(matches.isEmpty() ? "**none (false positive)**" : String.join("; ", matches))
                    .append("\n\n```\n").append(r.fragment() == null ? "(no fragment)\n" : r.fragment()).append("```\n\n");
            if (r.whatIsWrong() == null) {
                md.append("**Not explained.**\n");
            } else {
                md.append("**What is wrong:** ").append(r.whatIsWrong()).append("\n\n**Why it matters:** ")
                        .append(r.whyItMatters()).append("\n\n**How to avoid:** ").append(r.howToAvoid())
                        .append("\n\n_Model: ").append(r.model()).append("_\n");
            }
        }
        Path out = Path.of("..", "docs", "prompt-tuning", label() + ".md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, md);
        System.out.println("PROMPT TUNING: " + explained + "/" + rows.size() + " explained -> " + out.toAbsolutePath().normalize());
    }

    private long pending(long repoId) {
        return db.sql("""
                SELECT count(*) FROM issues i JOIN commits c ON c.id = i.commit_id
                WHERE c.repository_id = ? AND i.explanation_id IS NULL AND i.fragment IS NOT NULL""")
                .param(repoId).query(Long.class).single();
    }

    private long count(String sql) {
        return db.sql(sql).query(Long.class).single();
    }

    private static String sampleId(Path dir) {
        return dir.getFileName().toString().substring(0, 3);
    }

    private static String label() {
        String label = System.getenv("PROMPT_LABEL");
        return label == null || label.isBlank() ? "run" : label.replaceAll("[^\\w.-]", "_");
    }

    private static int words(String s) {
        return s.isBlank() ? 0 : s.strip().split("\\s+").length;
    }
}
