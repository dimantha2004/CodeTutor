package com.codetutor.account;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Students sign in with GitHub through the CodeTutor GitHub App; GitHub passwords never reach CodeTutor (6.4).
 * The React app uses the session cookie, with CSRF protection in its single-page-app form.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(a -> a
                        .requestMatchers("/api/github/webhook").permitAll() // checked by its HMAC signature
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .csrf(c -> c.spa().ignoringRequestMatchers("/api/github/webhook"))
                .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                        PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
                .oauth2Login(o -> o.loginPage("/").defaultSuccessUrl("/", true))
                .logout(l -> l.logoutUrl("/api/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));
        return http.build();
    }

    /** On every GitHub sign-in, create or refresh the student's row. Only the GitHub id and a display name are kept. */
    @Bean
    OAuth2UserService<OAuth2UserRequest, OAuth2User> githubUsers(JdbcClient db) {
        DefaultOAuth2UserService github = new DefaultOAuth2UserService();
        return request -> {
            OAuth2User user = github.loadUser(request);
            String name = user.getAttribute("name");
            if (name == null || name.isBlank()) name = user.getAttribute("login");
            db.sql("""
                    INSERT INTO users (role, display_name, github_user_id) VALUES ('STUDENT', ?, ?)
                    ON CONFLICT (github_user_id) DO UPDATE SET display_name = EXCLUDED.display_name""")
                    .params(name, CurrentUser.githubId(user)).update();
            return user;
        };
    }
}
