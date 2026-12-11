package dev.saul.agent.config;

import dev.saul.agent.common.FixedWindowCounter;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.jdbc.JdbcDaoImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    static final int MAX_LOGIN_FAILURES = 5;

    // ponytail: keyed by the username typed, so the map can grow under a flood of fake names; fine for a local demo
    private final FixedWindowCounter loginFailures = new FixedWindowCounter(Duration.ofMinutes(15), Clock.systemUTC());

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService userDetailsService(DataSource dataSource) {
        var jdbc = new JdbcDaoImpl();
        jdbc.setDataSource(dataSource);
        jdbc.setUsersByUsernameQuery("select username, password_hash, true from users where username = ?");
        jdbc.setAuthoritiesByUsernameQuery("select username, 'ROLE_' || role from users where username = ?");
        return username -> User.withUserDetails(jdbc.loadUserByUsername(username))
                .accountLocked(loginFailures.count(username) >= MAX_LOGIN_FAILURES)
                .build();
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth.requestMatchers("/api/v1/auth/login", "/actuator/health")
                        .permitAll()
                        // RefundService checks the role again from the database
                        .requestMatchers(HttpMethod.POST, "/api/v1/refunds/*/approve", "/api/v1/refunds/*/deny")
                        .hasRole("MANAGER")
                        .anyRequest()
                        .authenticated())
                .formLogin(form -> form.loginProcessingUrl("/api/v1/auth/login")
                        .successHandler((req, res, auth) -> {
                            loginFailures.reset(auth.getName());
                            res.setStatus(HttpServletResponse.SC_NO_CONTENT);
                        })
                        .failureHandler((req, res, ex) -> {
                            if (ex instanceof LockedException) {
                                json(res, 423, "locked", "Too many failed attempts. Try again in 15 minutes.");
                                return;
                            }
                            String username = req.getParameter("username");
                            if (username != null) {
                                loginFailures.hit(username);
                            }
                            json(res, 401, "bad_credentials", "Wrong username or password.");
                        }))
                .logout(logout -> logout.logoutUrl("/api/v1/auth/logout")
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .exceptionHandling(e -> e.authenticationEntryPoint(
                                (req, res, ex) -> json(res, 401, "unauthorized", "Log in first."))
                        .accessDeniedHandler((req, res, ex) -> json(res, 403, "forbidden", "You can't do that.")))
                .csrf(csrf -> csrf.spa())
                .build();
    }

    private static void json(HttpServletResponse res, int status, String error, String message) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.getWriter().write("{\"error\":\"" + error + "\",\"message\":\"" + message + "\"}");
    }
}
