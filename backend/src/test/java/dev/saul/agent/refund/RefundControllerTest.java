package dev.saul.agent.refund;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.saul.agent.common.ApiErrors;
import dev.saul.agent.config.SecurityConfig;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(RefundController.class)
@Import({SecurityConfig.class, ApiErrors.class})
class RefundControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    RefundService refunds;

    @MockitoBean
    DataSource dataSource;

    @Test
    void rejectsAnonymousUsers() throws Exception {
        mvc.perform(get("/api/v1/refunds/pending")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "employee", roles = "EMPLOYEE")
    void employeesCannotApproveOrDeny() throws Exception {
        for (String action : new String[] {"approve", "deny"}) {
            mvc.perform(post("/api/v1/refunds/1/" + action).with(csrf()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("forbidden"));
        }
        verify(refunds, never()).decide(anyLong(), anyString(), anyBoolean(), any());
    }

    @Test
    @WithMockUser(username = "manager", roles = "MANAGER")
    void managersReachTheServiceAsThemselves() throws Exception {
        mvc.perform(post("/api/v1/refunds/7/deny")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Too late\"}"))
                .andExpect(status().isOk());
        verify(refunds).decide(7, "manager", false, "Too late");

        mvc.perform(post("/api/v1/refunds/8/approve").with(csrf())).andExpect(status().isOk());
        verify(refunds).decide(eq(8L), eq("manager"), eq(true), isNull());
    }

    @Test
    @WithMockUser(username = "manager", roles = "MANAGER")
    void springErrorsKeepTheir4xxStatusInOurShape() throws Exception {
        mvc.perform(post("/api/v1/refunds/abc/approve").with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"));
        mvc.perform(get("/api/v1/refunds/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        mvc.perform(get("/api/v1/refunds/confirm"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("method_not_allowed"));
    }

    @Test
    @WithMockUser(username = "employee", roles = "EMPLOYEE")
    void confirmNeedsAProposalId() throws Exception {
        mvc.perform(post("/api/v1/refunds/confirm")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }
}
