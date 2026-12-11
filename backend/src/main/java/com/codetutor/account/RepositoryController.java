package com.codetutor.account;

import com.codetutor.github.GitHubClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** A student's connected repositories (proposal 5.4). Everything here needs consent first. */
@RestController
public class RepositoryController {

    private final CurrentUser currentUser;
    private final JdbcClient db;
    private final GitHubClient github;

    public RepositoryController(CurrentUser currentUser, JdbcClient db, GitHubClient github) {
        this.currentUser = currentUser;
        this.db = db;
        this.github = github;
    }

    public record Connected(long id, String fullName, OffsetDateTime connectedAt, String latestStatus,
                            OffsetDateTime latestAnalysedAt, Integer linesOfCode) {
    }

    public record Available(long githubRepoId, String fullName, String language, boolean connected) {
    }

    public record ConnectRequest(long githubRepoId) {
    }

    @GetMapping("/api/repositories")
    public List<Connected> connected(@AuthenticationPrincipal OAuth2User principal) {
        long userId = currentUser.withConsent(principal).id();
        return db.sql("""
                SELECT r.id, r.full_name, r.created_at AS connected_at,
                       c.status AS latest_status, c.analysed_at AS latest_analysed_at, c.lines_of_code
                FROM repositories r
                LEFT JOIN LATERAL (SELECT status, analysed_at, lines_of_code FROM commits
                                   WHERE repository_id = r.id ORDER BY committed_at DESC LIMIT 1) c ON true
                WHERE r.user_id = ? ORDER BY r.full_name""")
                .param(userId).query(Connected.class).list();
    }

    /** Repositories the student has granted the CodeTutor app on GitHub, and which of them are connected. */
    @GetMapping("/api/repositories/available")
    public List<Available> available(@AuthenticationPrincipal OAuth2User principal,
                                     @RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient client) {
        long userId = currentUser.withConsent(principal).id();
        Set<Long> connected = db.sql("SELECT github_repo_id FROM repositories WHERE user_id = ?")
                .param(userId).query(Long.class).set();
        return github.userRepositories(client.getAccessToken().getTokenValue()).stream()
                .map(r -> new Available(r.id(), r.fullName(), r.language(), connected.contains(r.id())))
                .collect(Collectors.toList());
    }

    /** Connects one repository and queues its latest default-branch commit for analysis. */
    @PostMapping("/api/repositories")
    @Transactional
    public ResponseEntity<Void> connect(@AuthenticationPrincipal OAuth2User principal,
                                        @RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient client,
                                        @RequestBody ConnectRequest request) {
        long userId = currentUser.withConsent(principal).id();
        // Re-checked on the server with the student's own token: never trust a repository id from the browser.
        GitHubClient.AvailableRepo repo = github.userRepositories(client.getAccessToken().getTokenValue()).stream()
                .filter(r -> r.id() == request.githubRepoId()).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not granted to CodeTutor"));

        Long repositoryId = db.sql("""
                INSERT INTO repositories (user_id, github_repo_id, installation_id, full_name) VALUES (?, ?, ?, ?)
                ON CONFLICT (github_repo_id) DO NOTHING RETURNING id""")
                .params(userId, repo.id(), repo.installationId(), repo.fullName())
                .query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Repository already connected"));

        GitHubClient.HeadCommit head = github.headCommit(repo.installationId(), repo.fullName(), repo.defaultBranch());
        db.sql("INSERT INTO commits (repository_id, sha, committed_at) VALUES (?, ?, ?)")
                .params(repositoryId, head.sha(), OffsetDateTime.parse(head.commit().committer().date()))
                .update();
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    /** Disconnecting deletes the repository's commits, issues and scores (cascade). */
    @DeleteMapping("/api/repositories/{id}")
    public ResponseEntity<Void> disconnect(@AuthenticationPrincipal OAuth2User principal, @PathVariable long id) {
        long userId = currentUser.get(principal).id();
        int deleted = db.sql("DELETE FROM repositories WHERE id = ? AND user_id = ?").params(id, userId).update();
        return deleted == 1 ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }
}
