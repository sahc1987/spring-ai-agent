package dev.saul.agent.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.saul.agent.common.ApiErrors;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.RestController;

// The mocked DataSource has no users, so every login fails: a 423 here proves made-up usernames get locked
// exactly like real ones (no way to tell which usernames exist). Each test uses its own IPs.
// No controllers: login is handled entirely by the security filters
@WebMvcTest(excludeFilters = @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = RestController.class))
@Import({SecurityConfig.class, ApiErrors.class})
class LoginThrottleTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    DataSource dataSource;

    @Test
    void locksAUsernameOnlyForTheIpThatFailed() throws Exception {
        for (int i = 0; i < SecurityConfig.MAX_LOGIN_FAILURES; i++) {
            login("manager", "10.0.0.1").andExpect(status().isUnauthorized());
        }
        login("manager", "10.0.0.1")
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.error").value("locked"));
        login("manager", "10.0.0.2")
                .andExpect(status().isUnauthorized()); // the real manager elsewhere isn't locked out
    }

    @Test
    void blocksAnIpThatGuessesManyUsernames() throws Exception {
        for (int i = 0; i < SecurityConfig.MAX_IP_FAILURES; i++) {
            login("user" + i, "10.0.0.3").andExpect(status().isUnauthorized());
        }
        login("someone-new", "10.0.0.3")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("too_many_requests"));
        login("someone-new", "10.0.0.4").andExpect(status().isUnauthorized());
    }

    @Test
    void cutsHugeUsernamesInTheLockoutKey() {
        var req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.5");
        req.setParameter("username", "x".repeat(10_000));
        assertThat(SecurityConfig.key(req)).isEqualTo("x".repeat(50) + "|10.0.0.5");
    }

    private ResultActions login(String username, String ip) throws Exception {
        return mvc.perform(post(SecurityConfig.LOGIN)
                .with(csrf())
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                })
                .param("username", username)
                .param("password", "wrong"));
    }
}
