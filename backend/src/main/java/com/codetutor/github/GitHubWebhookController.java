package com.codetutor.github;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;

/** Receives GitHub push webhooks and queues the pushed commit for analysis (proposal 5.2). */
@RestController
public class GitHubWebhookController {

    private final JdbcClient db;
    private final String secret;
    private final JsonMapper json = JsonMapper.builder().build();

    public GitHubWebhookController(JdbcClient db, @Value("${codetutor.github.webhook-secret}") String secret) {
        this.db = db;
        this.secret = secret;
    }

    @PostMapping("/api/github/webhook")
    public ResponseEntity<Void> receive(@RequestHeader("X-GitHub-Event") String event,
                                        @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
                                        @RequestBody byte[] body) {
        if (!validSignature(secret, body, signature)) return ResponseEntity.status(401).build();
        if (!"push".equals(event)) return ResponseEntity.noContent().build();

        PushEvent push = json.readValue(body, PushEvent.class);
        // ponytail: default branch only, so the trend is one line of snapshots; per-branch trends if students ask.
        boolean defaultBranch = ("refs/heads/" + push.repository().defaultBranch()).equals(push.ref());
        if (push.deleted() || push.headCommit() == null || !defaultBranch) return ResponseEntity.noContent().build();

        // Only repositories a student connected are known; anything else is ignored.
        db.sql("""
                INSERT INTO commits (repository_id, sha, committed_at)
                SELECT id, ?, ? FROM repositories WHERE github_repo_id = ?
                ON CONFLICT (repository_id, sha) DO NOTHING""")
                .params(push.after(), OffsetDateTime.parse(push.headCommit().timestamp()), push.repository().id())
                .update();
        return ResponseEntity.accepted().build();
    }

    /** HMAC-SHA256 of the raw body with the webhook secret, compared in constant time. Fails closed. */
    static boolean validSignature(String secret, byte[] body, String header) {
        if (secret == null || secret.isBlank() || header == null || !header.startsWith("sha256=")) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal(body);
            byte[] given = HexFormat.of().parseHex(header.substring(7));
            return MessageDigest.isEqual(expected, given);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PushEvent(String ref, String after, boolean deleted, Repository repository,
                     @JsonProperty("head_commit") HeadCommit headCommit) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Repository(long id, @JsonProperty("default_branch") String defaultBranch) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record HeadCommit(String timestamp) {
    }
}
