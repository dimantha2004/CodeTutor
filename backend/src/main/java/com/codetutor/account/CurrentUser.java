package com.codetutor.account;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Resolves the signed-in GitHub user to a CodeTutor user and checks consent (proposal 5.1, 5.7). */
@Component
public class CurrentUser {

    private final JdbcClient db;

    public CurrentUser(JdbcClient db) {
        this.db = db;
    }

    public record User(long id, String displayName, String role, boolean consentGiven) {
    }

    static long githubId(OAuth2User principal) {
        Object id = principal.getAttribute("id");
        if (!(id instanceof Number n)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return n.longValue();
    }

    /** 401 if the user no longer exists, e.g. after withdrawing from the study in another session. */
    public User get(OAuth2User principal) {
        return db.sql("""
                SELECT u.id, u.display_name, u.role,
                       EXISTS (SELECT 1 FROM consent_records k
                               WHERE k.user_id = u.id AND k.withdrawn_at IS NULL) AS consent_given
                FROM users u WHERE u.github_user_id = ?""")
                .param(githubId(principal)).query(User.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    /** No repository can be connected or analysed before written consent (proposal 5.1, 5.7). */
    public User withConsent(OAuth2User principal) {
        User user = get(principal);
        if (!user.consentGiven()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Consent required");
        return user;
    }
}
