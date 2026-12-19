package dev.saul.agent.config;

import dev.saul.agent.common.FixedWindowCounter;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.jdbc.JdbcDaoImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfig {

    static final String LOGIN = "/api/v1/auth/login";
    static final int MAX_LOGIN_FAILURES = 5; // per username and IP: a stranger can't lock someone else out
    static final int MAX_IP_FAILURES = 20; // per IP, any username: stops guessing many usernames

    // ponytail: in memory and keyed by what callers type, so the maps can grow under a flood of fake names;
    // fine for a local demo. Behind a proxy, set server.forward-headers-strategy=native so the IP is the client's.
    private final FixedWindowCounter userFailures = new FixedWindowCounter(Duration.ofMinutes(15), Clock.systemUTC());
    private final FixedWindowCounter ipFailures = new FixedWindowCounter(Duration.ofMinutes(15), Clock.systemUTC());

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
        return jdbc;
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth.requestMatchers(LOGIN, "/actuator/health")
                        .permitAll()
                        // RefundService checks the role again from the database
                        .requestMatchers(HttpMethod.POST, "/api/v1/refunds/*/approve", "/api/v1/refunds/*/deny")
                        .hasRole("MANAGER")
                        .anyRequest()
                        .authenticated())
                .addFilterBefore(loginThrottle(), UsernamePasswordAuthenticationFilter.class)
                .formLogin(form -> form.loginProcessingUrl(LOGIN)
                        .successHandler((req, res, auth) -> {
                            userFailures.reset(key(req));
                            res.setStatus(HttpServletResponse.SC_NO_CONTENT);
                        })
                        .failureHandler((req, res, ex) -> {
                            userFailures.hit(key(req));
                            ipFailures.hit(req.getRemoteAddr());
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

    /**
     * Blocks a login before the password is checked, so a blocked caller costs no bcrypt work and gets the same answer
     * whether the username exists or not.
     */
    private Filter loginThrottle() {
        return (request, response, chain) -> {
            var req = (HttpServletRequest) request;
            var res = (HttpServletResponse) response;
            if ("POST".equals(req.getMethod()) && (req.getContextPath() + LOGIN).equals(req.getRequestURI())) {
                if (ipFailures.count(req.getRemoteAddr()) >= MAX_IP_FAILURES) {
                    json(res, 429, "too_many_requests", "Too many failed logins from your network. Try again later.");
                    return;
                }
                if (userFailures.count(key(req)) >= MAX_LOGIN_FAILURES) {
                    json(res, 423, "locked", "Too many failed attempts. Try again in 15 minutes.");
                    return;
                }
            }
            chain.doFilter(request, response);
        };
    }

    /** Cut to the column size (50), so huge fake usernames can't make the counter's keys grow without limit. */
    static String key(HttpServletRequest req) {
        String username = String.valueOf(req.getParameter("username"));
        return username.substring(0, Math.min(username.length(), 50)) + "|" + req.getRemoteAddr();
    }

    private static void json(HttpServletResponse res, int status, String error, String message) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.getWriter().write("{\"error\":\"" + error + "\",\"message\":\"" + message + "\"}");
    }
}
