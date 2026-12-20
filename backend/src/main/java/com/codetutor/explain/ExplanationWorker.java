package com.codetutor.explain;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Gives every stored issue its teaching-style explanation (proposal 5.2, 5.4). Explanations are cached by rule,
 * category and anonymised fragment, so each is generated once and reused (3.2, R4). Runs apart from analysis,
 * so an LLM outage never fails a commit: unexplained issues simply wait for a later run.
 * ponytail: a finding the model can never answer stops the batch each run; add an attempts column if it happens.
 */
@Component
public class ExplanationWorker {

    private static final System.Logger LOG = System.getLogger(ExplanationWorker.class.getName());
    private static final int BATCH = 20;

    private final JdbcClient db;
    private final LlmClient llm;
    private final int maxCallsPerDay;

    public ExplanationWorker(JdbcClient db, LlmClient llm,
                             @Value("${codetutor.llm.max-calls-per-day}") int maxCallsPerDay) {
        this.db = db;
        this.llm = llm;
        this.maxCallsPerDay = maxCallsPerDay;
    }

    record Pending(long id, String analyser, String ruleId, String category, String severity, String filePath,
                   String message, String fragment) {
    }

    /**
     * At most one LLM call per run, so about 4 a minute: inside Groq's free-tier 10 requests and 8K tokens a minute.
     * Cache hits cost nothing and are linked without limit.
     */
    @Scheduled(fixedDelay = 15_000)
    public void explainPending() {
        if (!llm.configured()) return;
        List<Pending> batch = db.sql("""
                SELECT id, analyser, rule_id, category, severity, file_path, message, fragment FROM issues
                WHERE explanation_id IS NULL AND fragment IS NOT NULL ORDER BY id LIMIT ?""")
                .param(BATCH).query(Pending.class).list();
        boolean calledThisRun = false;
        for (Pending issue : batch) {
            String key = cacheKey(issue);
            Optional<Long> cached = db.sql("SELECT id FROM explanations WHERE cache_key = ?")
                    .param(key).query(Long.class).optional();
            long explanationId;
            if (cached.isPresent()) {
                explanationId = cached.get();
            } else if (calledThisRun) {
                return;
            } else {
                calledThisRun = true;
                if (callsToday() >= maxCallsPerDay) {
                    LOG.log(System.Logger.Level.WARNING, "Daily LLM call limit of " + maxCallsPerDay + " reached");
                    return;
                }
                try {
                    explanationId = generate(issue, key);
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "Explanation of issue " + issue.id() + " failed; retried later", e);
                    return;
                }
            }
            db.sql("UPDATE issues SET explanation_id = ? WHERE id = ?").params(explanationId, issue.id()).update();
        }
    }

    private long generate(Pending issue, String key) {
        String model = llm.modelFor(issue.severity());
        LlmClient.Explanation e = llm.explain(model, LlmClient.userPrompt(issue.analyser(), issue.ruleId(),
                issue.category(), issue.severity(), language(issue.filePath()), issue.message(), issue.fragment()));
        return db.sql("""
                INSERT INTO explanations (cache_key, what_is_wrong, why_it_matters, how_to_avoid, model)
                VALUES (?, ?, ?, ?, ?) RETURNING id""")
                .params(key, e.whatIsWrong(), e.whyItMatters(), e.howToAvoid(), model)
                .query(Long.class).single();
    }

    /** Explanations generated since midnight, i.e. LLM calls that succeeded today (3.2, R4). */
    private long callsToday() {
        return db.sql("SELECT count(*) FROM explanations WHERE created_at >= date_trunc('day', now())")
                .query(Long.class).single();
    }

    /** SHA-256 of rule + category + anonymised fragment (V1 schema). */
    static String cacheKey(Pending issue) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(String.join("\n",
                    issue.analyser() + ":" + issue.ruleId(), issue.category(), issue.fragment())
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Only the language goes to the LLM, never the file path, which can name the student or project. */
    static String language(String filePath) {
        String p = filePath.toLowerCase();
        if (p.endsWith(".java")) return "Java";
        if (p.endsWith(".component.html")) return "Angular component template";
        if (p.endsWith(".tsx")) return "TypeScript (React)";
        if (p.endsWith(".ts")) return "TypeScript";
        if (p.endsWith(".jsx")) return "JavaScript (React)";
        return "JavaScript";
    }
}
