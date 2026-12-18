package com.codetutor.account;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Students register with email and password, or sign in with Google or GitHub; passwords of Google and GitHub
 * never reach CodeTutor, and CodeTutor's own are kept only as BCrypt hashes (6.4). Whatever the method, the
 * principal's name is the CodeTutor user id (see CurrentUser). The React app uses the session cookie, with CSRF
 * protection in its single-page-app form.
 */
@Configuration
public class SecurityConfig {

    static final int MAX_FAILED_LOGINS = 5;
    static final String LOCK_MINUTES = "15";

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, JdbcClient db) throws Exception {
        http.authorizeHttpRequests(a -> a
                        .requestMatchers("/api/github/webhook").permitAll() // checked by its HMAC signature
                        .requestMatchers("/api/register", "/api/login").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .csrf(c -> c.spa().ignoringRequestMatchers("/api/github/webhook"))
                .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
                // Email and password, posted by the React app as a form; answers with status codes, not redirects.
                .formLogin(f -> f.loginPage("/").loginProcessingUrl("/api/login").usernameParameter("email")
                        .successHandler((request, response, auth) -> {
                            db.sql("UPDATE users SET failed_logins = 0, locked_until = NULL WHERE id = ?")
                                    .param(Long.parseLong(auth.getName())).update();
                            response.setStatus(HttpStatus.NO_CONTENT.value());
                        })
                        .failureHandler((request, response, e) -> {
                            if (!(e instanceof LockedException)) countFailedLogin(db, request.getParameter("email"));
                            jsonError(response, e instanceof LockedException
                                    ? "Too many wrong passwords. Try again in " + LOCK_MINUTES + " minutes."
                                    : "Email or password is not correct.");
                        }))
                .oauth2Login(o -> o.loginPage("/").defaultSuccessUrl("/", true)
                        .failureHandler((request, response, e) -> response.sendRedirect("/?error=" + errorCode(e))))
                .logout(l -> l.logoutUrl("/api/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder(); // BCrypt, upgradeable later
    }

    /** Looks a student up by email; the returned username is their user id, which becomes the principal's name. */
    @Bean
    UserDetailsService passwordUsers(JdbcClient db) {
        return email -> db.sql("""
                        SELECT id, password_hash, role, locked_until FROM users
                        WHERE email = ? AND password_hash IS NOT NULL""")
                .param(email == null ? "" : email.strip().toLowerCase())
                .query((rs, n) -> {
                    OffsetDateTime lockedUntil = rs.getObject("locked_until", OffsetDateTime.class);
                    return User.withUsername(String.valueOf(rs.getLong("id")))
                            .password(rs.getString("password_hash"))
                            .roles(rs.getString("role"))
                            .accountLocked(lockedUntil != null && lockedUntil.isAfter(OffsetDateTime.now()))
                            .build();
                })
                .optional().orElseThrow(() -> new UsernameNotFoundException("No such user"));
    }

    /** The fifth wrong password in a row locks the account for LOCK_MINUTES minutes and starts the count again. */
    private static void countFailedLogin(JdbcClient db, String email) {
        if (email == null) return;
        db.sql("""
                UPDATE users SET
                    locked_until = CASE WHEN failed_logins + 1 >= ? THEN now() + interval '%s minutes' ELSE locked_until END,
                    failed_logins = CASE WHEN failed_logins + 1 >= ? THEN 0 ELSE failed_logins + 1 END
                WHERE email = ? AND password_hash IS NOT NULL""".formatted(LOCK_MINUTES))
                .params(MAX_FAILED_LOGINS, MAX_FAILED_LOGINS, email.strip().toLowerCase()).update();
    }

    private static void jsonError(jakarta.servlet.http.HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"message\":\"" + message + "\"}"); // fixed messages only, nothing user-typed
    }

    /** Only known codes reach the URL, so the redirect cannot carry anything a third party typed. */
    private static String errorCode(AuthenticationException e) {
        String code = e instanceof OAuth2AuthenticationException o ? o.getError().getErrorCode() : "";
        return code.equals(OAuthAccounts.EMAIL_IN_USE) || code.equals(OAuthAccounts.GITHUB_IN_USE) ? code : "sign_in_failed";
    }

    /**
     * Google and GitHub sign-ins go through OAuthAccounts. The principal keeps only the CodeTutor user id: no
     * GitHub or Google profile data stays in the session.
     */
    @Bean
    OAuth2UserService<OAuth2UserRequest, OAuth2User> oauthUsers(OAuthAccounts accounts) {
        DefaultOAuth2UserService provider = new DefaultOAuth2UserService();
        return request -> {
            OAuth2User user = provider.loadUser(request);
            long userId = accounts.signIn(request.getClientRegistration().getRegistrationId(), user.getAttributes(),
                    CurrentUser.userId(SecurityContextHolder.getContext().getAuthentication()));
            return new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_STUDENT"),
                    Map.of("codetutor_user_id", String.valueOf(userId)), "codetutor_user_id");
        };
    }
}
