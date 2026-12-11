package com.codetutor.account;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;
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

    private final RequestPostProcessor student = oauth2Login().attributes(a -> a.put("id", GITHUB_ID));

    @BeforeEach
    void signedUpStudent() {
        db.sql("INSERT INTO users (role, display_name, github_user_id) VALUES ('STUDENT', 'Test student', ?)")
                .param(GITHUB_ID).update();
    }

    @Test
    void apiNeedsSignIn() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void nothingBeforeConsentThenConsentUnlocksRepositories() throws Exception {
        mvc.perform(get("/api/me").with(student))
                .andExpect(jsonPath("$.consentGiven").value(false))
                .andExpect(jsonPath("$.infoSheetVersion").value("1.0"));
        mvc.perform(get("/api/repositories").with(student)).andExpect(status().isForbidden());

        mvc.perform(post("/api/consent").with(student)).andExpect(status().isForbidden()); // no CSRF token
        mvc.perform(post("/api/consent").with(student).with(csrf()))
                .andExpect(jsonPath("$.consentGiven").value(true));

        mvc.perform(get("/api/repositories").with(student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void withdrawalDeletesTheParticipantAndAllTheirData() throws Exception {
        mvc.perform(post("/api/consent").with(student).with(csrf())).andExpect(status().isOk());
        long userId = db.sql("SELECT id FROM users WHERE github_user_id = ?").param(GITHUB_ID).query(Long.class).single();
        db.sql("""
                INSERT INTO repositories (user_id, github_repo_id, installation_id, full_name)
                VALUES (?, -42, -1, 'test/withdraw')""").param(userId).update();

        mvc.perform(post("/api/consent/withdraw").with(student).with(csrf())).andExpect(status().isNoContent());

        assertThat(db.sql("SELECT count(*) FROM users WHERE id = ?").param(userId).query(Long.class).single()).isZero();
        assertThat(db.sql("SELECT count(*) FROM repositories WHERE user_id = ?").param(userId).query(Long.class).single())
                .isZero();
        assertThat(db.sql("SELECT count(*) FROM consent_records WHERE user_id = ?").param(userId).query(Long.class)
                .single()).isZero();
        mvc.perform(get("/api/me").with(student)).andExpect(status().isUnauthorized());
    }

    @Test
    void webhookNeedsNoSessionOrCsrfButAValidSignature() throws Exception {
        mvc.perform(post("/api/github/webhook").header("X-GitHub-Event", "push").content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
