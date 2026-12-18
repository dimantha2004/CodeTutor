package com.codetutor.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** A student registers with email and password and is signed in straight away. New accounts are always students. */
@RestController
public class RegistrationController {

    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    static final int MIN_PASSWORD = 10;

    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final HttpSessionSecurityContextRepository sessions = new HttpSessionSecurityContextRepository();

    public RegistrationController(JdbcClient db, PasswordEncoder passwords) {
        this.db = db;
        this.passwords = passwords;
    }

    public record Registration(String displayName, String email, String password) {
    }

    /** 201 and signed in, or 400/409 with a message for the form. */
    @PostMapping("/api/register")
    public ResponseEntity<Map<String, String>> register(@RequestBody Registration r, HttpServletRequest request,
                                                        HttpServletResponse response) {
        String name = r.displayName() == null ? "" : r.displayName().strip();
        String email = r.email() == null ? "" : r.email().strip().toLowerCase();
        String password = r.password() == null ? "" : r.password();
        if (name.isEmpty() || name.length() > 100) return error(HttpStatus.BAD_REQUEST, "Enter your name (up to 100 characters).");
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) return error(HttpStatus.BAD_REQUEST, "Enter a valid email address.");
        // BCrypt reads at most 72 bytes, so longer passwords would be silently cut.
        if (password.length() < MIN_PASSWORD || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return error(HttpStatus.BAD_REQUEST, "Use a password of " + MIN_PASSWORD + " to 72 characters.");
        }

        Optional<Long> userId = db.sql("""
                INSERT INTO users (role, display_name, email, password_hash) VALUES ('STUDENT', ?, ?, ?)
                ON CONFLICT (email) DO NOTHING RETURNING id""")
                .params(name, email, passwords.encode(password)).query(Long.class).optional();
        if (userId.isEmpty()) {
            return error(HttpStatus.CONFLICT, "Could not create an account with this email. If you already have one, log in instead.");
        }

        // Sign in: a new session id (no session fixation), then the same principal a password login gives.
        request.getSession(true);
        request.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                String.valueOf(userId.get()), null, AuthorityUtils.createAuthorityList("ROLE_STUDENT")));
        SecurityContextHolder.setContext(context);
        sessions.saveContext(context, request, response);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }
}
