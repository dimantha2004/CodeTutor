package com.codetutor.account;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;

/**
 * Which CodeTutor user a Google or GitHub sign-in belongs to. Google signs in or creates an account. GitHub does
 * the same when nobody is signed in; when a student is already signed in, it connects GitHub to their account
 * instead (the "Connect GitHub" button runs the same sign-in flow). Only ids, a display name, the GitHub login
 * and a verified Google email are kept (5.7).
 */
@Component
public class OAuthAccounts {

    /** Error codes the sign-in page shows a message for. */
    public static final String EMAIL_IN_USE = "email_in_use";
    public static final String GITHUB_IN_USE = "github_in_use";

    private final JdbcClient db;

    public OAuthAccounts(JdbcClient db) {
        this.db = db;
    }

    /** Returns the CodeTutor user id. signedInUserId is the current session's user, or null. */
    @Transactional
    public long signIn(String registrationId, Map<String, Object> attributes, Long signedInUserId) {
        return switch (registrationId) {
            case "google" -> google(attributes);
            case "github" -> github(attributes, signedInUserId);
            default -> throw error("unknown_provider");
        };
    }

    private long google(Map<String, Object> a) {
        String sub = String.valueOf(a.get("sub"));
        Optional<Long> existing = db.sql("SELECT id FROM users WHERE google_sub = ?").param(sub).query(Long.class).optional();
        if (existing.isPresent()) return existing.get();

        String email = Boolean.TRUE.equals(a.get("email_verified")) && a.get("email") instanceof String e
                ? e.strip().toLowerCase() : null;
        // Never merged with a password account on email alone: whoever registered that email first could take
        // over the Google user's account. The student logs in with the password instead.
        if (email != null && db.sql("SELECT count(*) FROM users WHERE email = ?").param(email).query(Long.class).single() > 0) {
            throw error(EMAIL_IN_USE);
        }
        return db.sql("INSERT INTO users (role, display_name, email, google_sub) VALUES ('STUDENT', ?, ?, ?) RETURNING id")
                .params(displayName(a.get("name"), email), email, sub).query(Long.class).single();
    }

    private long github(Map<String, Object> a, Long signedInUserId) {
        if (!(a.get("id") instanceof Number n)) throw error("invalid_github_user");
        long githubId = n.longValue();
        String login = a.get("login") instanceof String l ? l : null;
        Optional<Long> owner = db.sql("SELECT id FROM users WHERE github_user_id = ?").param(githubId)
                .query(Long.class).optional();

        if (signedInUserId != null) {
            if (owner.isPresent() && owner.get() != signedInUserId.longValue()) throw error(GITHUB_IN_USE);
            db.sql("UPDATE users SET github_user_id = ?, github_login = ? WHERE id = ?")
                    .params(githubId, login, signedInUserId).update();
            return signedInUserId;
        }
        if (owner.isPresent()) {
            db.sql("UPDATE users SET github_login = ? WHERE id = ?").params(login, owner.get()).update();
            return owner.get();
        }
        return db.sql("""
                INSERT INTO users (role, display_name, github_user_id, github_login) VALUES ('STUDENT', ?, ?, ?)
                RETURNING id""").params(displayName(a.get("name"), login), githubId, login).query(Long.class).single();
    }

    private static String displayName(Object name, String fallback) {
        if (name instanceof String s && !s.isBlank()) return s.strip();
        return fallback == null ? "Student" : fallback;
    }

    private static OAuth2AuthenticationException error(String code) {
        return new OAuth2AuthenticationException(new OAuth2Error(code));
    }
}
