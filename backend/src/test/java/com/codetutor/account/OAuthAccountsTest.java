package com.codetutor.account;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Which account a Google or GitHub sign-in lands in; real database, rolled back afterwards. */
@SpringBootTest
@Transactional
class OAuthAccountsTest {

    @Autowired OAuthAccounts accounts;
    @Autowired JdbcClient db;

    @Test
    void googleCreatesAStudentOnceThenSignsThemIn() {
        Map<String, Object> google = Map.of("sub", "g-test-1", "name", "Nimal Silva",
                "email", "Nimal@Example.com", "email_verified", true);

        long id = accounts.signIn("google", google, null);

        assertThat(accounts.signIn("google", google, null)).isEqualTo(id);
        assertThat(db.sql("SELECT role || ' ' || display_name || ' ' || email FROM users WHERE id = ?").param(id)
                .query(String.class).single()).isEqualTo("STUDENT Nimal Silva nimal@example.com");
    }

    @Test
    void googleIsNeverMergedIntoAPasswordAccountByEmail() {
        db.sql("INSERT INTO users (role, display_name, email, password_hash) VALUES ('STUDENT', 'A', 'mine@example.com', 'x')")
                .update();

        assertThatThrownBy(() -> accounts.signIn("google",
                Map.of("sub", "g-test-2", "email", "mine@example.com", "email_verified", true), null))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        e -> assertThat(e.getError().getErrorCode()).isEqualTo(OAuthAccounts.EMAIL_IN_USE));
        // An unverified Google email is not kept, so it cannot collide.
        long id = accounts.signIn("google", Map.of("sub", "g-test-3", "email", "mine@example.com", "email_verified", false), null);
        assertThat(db.sql("SELECT email IS NULL FROM users WHERE id = ?").param(id).query(Boolean.class).single()).isTrue();
    }

    @Test
    void githubConnectsToTheSignedInAccount() {
        long me = db.sql("INSERT INTO users (role, display_name, email) VALUES ('STUDENT', 'Me', 'me@example.com') RETURNING id")
                .query(Long.class).single();

        long id = accounts.signIn("github", Map.of("id", -501, "login", "me-on-github"), me);

        assertThat(id).isEqualTo(me);
        assertThat(db.sql("SELECT github_user_id || ' ' || github_login FROM users WHERE id = ?").param(me)
                .query(String.class).single()).isEqualTo("-501 me-on-github");
        // Signing in with GitHub later, signed out, lands in the same account.
        assertThat(accounts.signIn("github", Map.of("id", -501, "login", "me-on-github"), null)).isEqualTo(me);
    }

    @Test
    void aGitHubAccountBelongsToOneStudentOnly() {
        db.sql("INSERT INTO users (role, display_name, github_user_id) VALUES ('STUDENT', 'Owner', -502)").update();
        long other = db.sql("INSERT INTO users (role, display_name) VALUES ('STUDENT', 'Other') RETURNING id")
                .query(Long.class).single();

        assertThatThrownBy(() -> accounts.signIn("github", Map.of("id", -502, "login", "taken"), other))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        e -> assertThat(e.getError().getErrorCode()).isEqualTo(OAuthAccounts.GITHUB_IN_USE));
    }

    @Test
    void githubSignInWithoutAnAccountCreatesOne() {
        long id = accounts.signIn("github", Map.of("id", -503, "login", "newcomer"), null);
        assertThat(db.sql("SELECT display_name || ' ' || github_login FROM users WHERE id = ?").param(id)
                .query(String.class).single()).isEqualTo("newcomer newcomer");
    }
}
