package dev.saul.agent.chat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.saul.agent.common.ApiErrors;
import dev.saul.agent.config.SecurityConfig;
import dev.saul.agent.refund.RefundService;
import dev.saul.agent.refund.RefundService.Proposal;
import dev.saul.agent.tools.RefundTools;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.ArgumentMatchers;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ChatController.class)
@Import({SecurityConfig.class, ApiErrors.class})
class ChatControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean(answers = Answers.RETURNS_DEEP_STUBS)
    ChatClient agent;

    @MockitoBean
    DataSource dataSource;

    @MockitoBean
    RefundService refunds;

    @MockitoBean
    ChatHistory history;

    @Test
    @WithMockUser(username = "employee", roles = "EMPLOYEE")
    void rejectsAConversationIdThatCouldReachAnotherSession() throws Exception {
        mvc.perform(get("/api/v1/chat/sessions/x:y/messages")).andExpect(status().isBadRequest());
        verifyNoInteractions(history);
    }

    static final String VALID = """
            {"conversationId":"c-1","message":"Where is ORD-1042?"}""";

    @Test
    void rejectsAnonymousUsers() throws Exception {
        mvc.perform(post("/api/v1/chat")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
    }

    @Test
    @WithMockUser(username = "employee", roles = "EMPLOYEE")
    void rejectsMissingCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "employee", roles = "EMPLOYEE")
    void rejectsInvalidConversationId() throws Exception {
        mvc.perform(post("/api/v1/chat")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"conversationId":"../other-user","message":"hi"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    @Test
    @WithMockUser(username = "rate-limited", roles = "EMPLOYEE") // own user: counters outlive a single test
    void rejectsThe21stMessageInAMinute() throws Exception {
        for (int i = 0; i < ChatController.PER_MINUTE; i++) {
            mvc.perform(post("/api/v1/chat")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID))
                    .andExpect(status().isOk());
        }
        mvc.perform(post("/api/v1/chat")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("too_many_requests"))
                .andExpect(jsonPath("$.message").value("Message limit reached. Try again later."));
    }

    @Test
    @WithMockUser(username = "employee", roles = "EMPLOYEE")
    void returnsTheAgentAnswer() throws Exception {
        when(agent.prompt()
                        .user(any(String.class))
                        .toolContext(Map.of(RefundTools.USERNAME, "employee"))
                        .advisors(ArgumentMatchers.<Consumer<ChatClient.AdvisorSpec>>any())
                        .call()
                        .content())
                .thenReturn("In transit with UPS.");
        when(refunds.openProposal("employee"))
                .thenReturn(Optional.of(new Proposal(UUID.randomUUID(), "ORD-1042", 2499, "Damaged")));

        mvc.perform(post("/api/v1/chat")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("In transit with UPS."))
                .andExpect(jsonPath("$.pendingRefund.amountCents").value(2499));
    }
}
