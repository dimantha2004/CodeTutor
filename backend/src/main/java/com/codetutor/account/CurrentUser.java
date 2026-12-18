package com.codetutor.account;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Resolves the signed-in user and checks consent (proposal 5.1, 5.7). Every sign-in method (password, Google,
 * GitHub) puts the CodeTutor user id in the principal's name, so this needs no knowledge of how they signed in.
 */
@Component
public class CurrentUser {

    private final JdbcClient db;

    public CurrentUser(JdbcClient db) {
        this.db = db;
    }

    public record User(long id, String displayName, String role, boolean consentGiven) {
    }

    /** The CodeTutor user id of a signed-in session, or null for none. */
    static Long userId(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return null;
        try {
            return Long.parseLong(auth.getName());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 401 if the user no longer exists, e.g. after withdrawing from the study in another session. */
    public User get(Authentication auth) {
        Long id = userId(auth);
        if (id == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return db.sql("""
                SELECT u.id, u.display_name, u.role,
                       EXISTS (SELECT 1 FROM consent_records k
                               WHERE k.user_id = u.id AND k.withdrawn_at IS NULL) AS consent_given
                FROM users u WHERE u.id = ?""")
                .param(id).query(User.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    /** No repository can be connected or analysed before written consent (proposal 5.1, 5.7). */
    public User withConsent(Authentication auth) {
        User user = get(auth);
        if (!user.consentGiven()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Consent required");
        return user;
    }
}
