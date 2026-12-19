package dev.saul.agent.user;

import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Who is logged in, so the app knows whether to show the login form and the manager's approvals screen. */
@RestController
class MeController {

    record Me(String username, String displayName, String role) {}

    private final JdbcClient jdbc;

    MeController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 401 if the user was removed while still logged in, so the app shows the login form instead of an error. */
    @GetMapping("/api/v1/auth/me")
    Me me(Principal user) {
        return jdbc.sql("select username, display_name, role from users where username = :username")
                .param("username", user.getName())
                .query(Me.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Log in first."));
    }
}
