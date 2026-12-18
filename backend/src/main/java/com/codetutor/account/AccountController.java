package com.codetutor.account;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user, and giving or withdrawing consent (proposal 5.7, App. D). */
@RestController
public class AccountController {

    private final CurrentUser currentUser;
    private final JdbcClient db;
    private final String infoSheetVersion;

    public AccountController(CurrentUser currentUser, JdbcClient db,
                             @Value("${codetutor.consent.info-sheet-version}") String infoSheetVersion) {
        this.currentUser = currentUser;
        this.db = db;
        this.infoSheetVersion = infoSheetVersion;
    }

    /** email and githubLogin are null when not given / GitHub is not connected yet. */
    public record Me(String displayName, String role, boolean consentGiven, String infoSheetVersion,
                     String email, String githubLogin, boolean githubConnected) {
    }

    @GetMapping("/api/me")
    public Me me(Authentication principal) {
        CurrentUser.User user = currentUser.get(principal);
        return db.sql("SELECT email, github_login, github_user_id IS NOT NULL FROM users WHERE id = ?")
                .param(user.id())
                .query((rs, n) -> new Me(user.displayName(), user.role(), user.consentGiven(), infoSheetVersion,
                        rs.getString(1), rs.getString(2), rs.getBoolean(3)))
                .single();
    }

    /** Records consent to the current information sheet. Giving it twice is harmless. */
    @PostMapping("/api/consent")
    public Me giveConsent(Authentication principal) {
        CurrentUser.User user = currentUser.get(principal);
        if (!user.consentGiven()) {
            db.sql("INSERT INTO consent_records (user_id, info_sheet_version) VALUES (?, ?)")
                    .params(user.id(), infoSheetVersion).update();
        }
        return me(principal);
    }

    /**
     * Withdrawal deletes the participant and, by cascade, all their repositories, commits, issues and scores,
     * then signs them out (proposal 5.7: withdraw at any time, data deleted).
     */
    @PostMapping("/api/consent/withdraw")
    @Transactional
    public ResponseEntity<Void> withdraw(Authentication principal, HttpServletRequest request)
            throws ServletException {
        db.sql("DELETE FROM users WHERE id = ?").param(currentUser.get(principal).id()).update();
        request.logout();
        return ResponseEntity.noContent().build();
    }
}
