package com.codetutor.github;

import com.codetutor.analysis.AnalysisService;
import com.codetutor.analysis.SourceFiles;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Picks up pending commits, fetches their supported source files from GitHub into a temporary folder,
 * analyses them and always removes the folder afterwards (proposal 5.2, 6.4).
 * ponytail: one commit at a time on the scheduler thread; add a pool with SKIP LOCKED if the queue backs up.
 */
@Component
public class CommitWorker {

    private static final System.Logger LOG = System.getLogger(CommitWorker.class.getName());
    private static final long MAX_FILE_BYTES = 1_000_000;

    private final JdbcClient db;
    private final GitHubClient github;
    private final AnalysisService analysis;

    private final int maxCommitsPerDay;

    public CommitWorker(JdbcClient db, GitHubClient github, AnalysisService analysis,
                        @Value("${codetutor.analysis.max-commits-per-day}") int maxCommitsPerDay) {
        this.db = db;
        this.github = github;
        this.analysis = analysis;
        this.maxCommitsPerDay = maxCommitsPerDay;
    }

    record Pending(long id, String sha, String fullName, long installationId) {
    }

    @Scheduled(fixedDelay = 5000)
    public void analyseNextPending() {
        // Only commits of students with active consent are analysed (proposal 5.7), and only so many a day,
        // since each one leads to LLM calls (3.2, R4). The rest wait for tomorrow.
        db.sql("""
                SELECT c.id, c.sha, r.full_name, r.installation_id
                FROM commits c JOIN repositories r ON r.id = c.repository_id
                WHERE c.status = 'PENDING'
                  AND EXISTS (SELECT 1 FROM consent_records k
                              WHERE k.user_id = r.user_id AND k.withdrawn_at IS NULL)
                  AND (SELECT count(*) FROM commits WHERE analysed_at >= date_trunc('day', now())) < ?
                ORDER BY c.committed_at LIMIT 1""")
                .param(maxCommitsPerDay).query(Pending.class).optional()
                .ifPresent(this::analyse);
    }

    void analyse(Pending commit) {
        Path src = null;
        try {
            src = Files.createTempDirectory("codetutor-src-");
            fetchSources(commit, src);
            analysis.analyse(commit.id(), src);
        } catch (Exception e) {
            LOG.log(System.Logger.Level.ERROR, "Analysis of commit " + commit.id() + " failed", e);
            db.sql("UPDATE commits SET status = 'FAILED', analysed_at = now() WHERE id = ?").param(commit.id()).update();
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally {
            SourceFiles.deleteRecursively(src);
        }
    }

    /** Writes only supported source files (data minimisation, 5.7) and never outside src. */
    private void fetchSources(Pending commit, Path src) throws Exception {
        GitHubClient.Tree tree = github.tree(commit.installationId(), commit.fullName(), commit.sha().strip());
        if (tree.truncated()) {
            LOG.log(System.Logger.Level.WARNING, "File tree of commit " + commit.id() + " is truncated by GitHub");
        }
        for (GitHubClient.Tree.Entry entry : tree.tree()) {
            if (!"blob".equals(entry.type()) || !SourceFiles.isSupported(entry.path())
                    || entry.size() == null || entry.size() > MAX_FILE_BYTES) continue;
            Path target = src.resolve(entry.path()).normalize();
            if (!target.startsWith(src)) continue; // path traversal guard
            Files.createDirectories(target.getParent());
            Files.write(target, github.blob(commit.installationId(), commit.fullName(), entry.sha()));
        }
    }
}
