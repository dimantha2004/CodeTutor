package com.codetutor.account;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sign-in, consent and withdrawal rules (proposal 5.1, 5.7) against the real database; rolled back afterwards. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AccountFlowTest {

    private static final long GITHUB_ID = -42; // never a real GitHub id

    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;

    private long studentId;
    private RequestPostProcessor student;

    @BeforeEach
    void signedUpStudent() {
        studentId = db.sql("""
                INSERT INTO users (role, display_name, github_user_id) VALUES ('STUDENT', 'Test student', ?)
                RETURNING id""").param(GITHUB_ID).query(Long.class).single();
        student = user(String.valueOf(studentId)); // every sign-in method names the principal by user id
    }

    @Test
    void apiNeedsSignIn() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void nothingBeforeConsentThenConsentUnlocksRepositories() throws Exception {
        mvc.perform(get("/api/me").with(student))
                .andExpect(jsonPath("$.consentGiven").value(false))
                .andExpect(jsonPath("$.infoSheetVersion").value("1.0"))
                .andExpect(jsonPath("$.githubConnected").value(true));
        mvc.perform(get("/api/repositories").with(student)).andExpect(status().isForbidden());

        mvc.perform(post("/api/consent").with(student)).andExpect(status().isForbidden()); // no CSRF token
        mvc.perform(post("/api/consent").with(student).with(csrf()))
                .andExpect(jsonPath("$.consentGiven").value(true));

        mvc.perform(get("/api/repositories").with(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        // No GitHub token in this session: the page is told to connect GitHub, not redirected.
        mvc.perform(get("/api/repositories/available").with(student)).andExpect(status().isConflict());
    }

    @Test
    void registerSignsInWithoutGitHub() throws Exception {
        MockHttpSession session = register("New Student", " New.Student@Example.com ", "correct horse battery");

        mvc.perform(get("/api/me").session(session))
                .andExpect(jsonPath("$.displayName").value("New Student"))
                .andExpect(jsonPath("$.email").value("new.student@example.com"))
                .andExpect(jsonPath("$.githubConnected").value(false))
                .andExpect(jsonPath("$.role").value("STUDENT"));
        assertThat(db.sql("SELECT password_hash FROM users WHERE email = 'new.student@example.com'")
                .query(String.class).single()).startsWith("{bcrypt}").doesNotContain("correct horse");
    }

    @Test
    void registrationIsValidated() throws Exception {
        register("Someone", "taken@example.com", "long enough password");
        postRegistration("Other", "TAKEN@example.com", "long enough password").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("log in instead")));
        postRegistration("Other", "short@example.com", "short").andExpect(status().isBadRequest());
        postRegistration("Other", "not-an-email", "long enough password").andExpect(status().isBadRequest());
        postRegistration(" ", "blank@example.com", "long enough password").andExpect(status().isBadRequest());
        postRegistration("Other", "long@example.com", "x".repeat(73)).andExpect(status().isBadRequest());
    }

    @Test
    void passwordLoginAndLockoutAfterFiveWrongPasswords() throws Exception {
        register("Login Student", "login@example.com", "the right password");

        mvc.perform(post("/api/login").with(csrf()).param("email", "LOGIN@example.com").param("password", "the right password"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/login").with(csrf()).param("email", "nobody@example.com").param("password", "whatever it is"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Email or password is not correct."));

        for (int i = 0; i < SecurityConfig.MAX_FAILED_LOGINS; i++) {
            mvc.perform(post("/api/login").with(csrf()).param("email", "login@example.com").param("password", "wrong password"))
                    .andExpect(status().isUnauthorized());
        }
        // Locked: even the right password is refused for now.
        mvc.perform(post("/api/login").with(csrf()).param("email", "login@example.com").param("password", "the right password"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Too many wrong passwords")));
    }

    @Test
    void withdrawalDeletesTheParticipantAndAllTheirData() throws Exception {
        mvc.perform(post("/api/consent").with(student).with(csrf())).andExpect(status().isOk());
        db.sql("""
                INSERT INTO repositories (user_id, github_repo_id, installation_id, full_name)
                VALUES (?, -42, -1, 'test/withdraw')""").param(studentId).update();

        mvc.perform(post("/api/consent/withdraw").with(student).with(csrf())).andExpect(status().isNoContent());

        assertThat(db.sql("SELECT count(*) FROM users WHERE id = ?").param(studentId).query(Long.class).single()).isZero();
        assertThat(db.sql("SELECT count(*) FROM repositories WHERE user_id = ?").param(studentId).query(Long.class).single())
                .isZero();
        assertThat(db.sql("SELECT count(*) FROM consent_records WHERE user_id = ?").param(studentId).query(Long.class)
                .single()).isZero();
        mvc.perform(get("/api/me").with(student)).andExpect(status().isUnauthorized());
    }

    @Test
    void webhookNeedsNoSessionOrCsrfButAValidSignature() throws Exception {
        mvc.perform(post("/api/github/webhook").header("X-GitHub-Event", "push").content("{}"))
                .andExpect(status().isUnauthorized());
    }

    private MockHttpSession register(String name, String email, String password) throws Exception {
        return (MockHttpSession) postRegistration(name, email, password).andExpect(status().isCreated())
                .andReturn().getRequest().getSession(false);
    }

    private org.springframework.test.web.servlet.ResultActions postRegistration(String name, String email, String password)
            throws Exception {
        return mvc.perform(post("/api/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"displayName": "%s", "email": "%s", "password": "%s"}""".formatted(name, email, password)));
    }
}
