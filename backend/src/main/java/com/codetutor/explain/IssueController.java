package com.codetutor.explain;

import com.codetutor.account.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The explained issues of one of the student's own commits (proposal 5.2). Each comes with its rule name so it
 * can be checked (5.5). Issues not yet explained are left out: raw analyser output is never shown alone (1.2.2).
 */
@RestController
public class IssueController {

    private final CurrentUser currentUser;
    private final JdbcClient db;

    public IssueController(CurrentUser currentUser, JdbcClient db) {
        this.currentUser = currentUser;
        this.db = db;
    }

    public record ExplainedIssue(long id, String analyser, String ruleId, String category, String severity,
                                 String filePath, int startLine, int endLine,
                                 String whatIsWrong, String whyItMatters, String howToAvoid) {
    }

    /** Another student's commit gives an empty list, the same as a commit with no issues. */
    @GetMapping("/api/commits/{commitId}/issues")
    public List<ExplainedIssue> issues(Authentication principal, @PathVariable long commitId) {
        long userId = currentUser.withConsent(principal).id();
        return db.sql("""
                SELECT i.id, i.analyser, i.rule_id, i.category, i.severity, i.file_path, i.start_line, i.end_line,
                       e.what_is_wrong, e.why_it_matters, e.how_to_avoid
                FROM issues i
                JOIN explanations e ON e.id = i.explanation_id
                JOIN commits c ON c.id = i.commit_id
                JOIN repositories r ON r.id = c.repository_id
                WHERE i.commit_id = ? AND r.user_id = ?
                ORDER BY i.file_path, i.start_line, i.rule_id""")
                .params(commitId, userId).query(ExplainedIssue.class).list();
    }
}
