package dev.saul.agent.chat;

import dev.saul.agent.common.FixedWindowCounter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/chat")
class ChatController {

    record ChatRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9-]{1,64}")
            String conversationId,

            @NotBlank @Size(max = 2000) String message) {}

    record ChatResponse(String answer) {}

    static final int PER_MINUTE = 20;
    static final int PER_DAY = 200;

    private final ChatClient agent;
    private final FixedWindowCounter perMinute = new FixedWindowCounter(Duration.ofMinutes(1), Clock.systemUTC());
    private final FixedWindowCounter perDay = new FixedWindowCounter(Duration.ofDays(1), Clock.systemUTC());

    ChatController(ChatClient agent) {
        this.agent = agent;
    }

    @PostMapping
    ChatResponse chat(@Valid @RequestBody ChatRequest req, Principal user) {
        String username = user.getName();
        if (perMinute.hit(username) > PER_MINUTE || perDay.hit(username) > PER_DAY) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Message limit reached. Try again later.");
        }
        // Session id is scoped to the logged-in user, so nobody can read another user's history.
        String answer = agent.prompt()
                .user(req.message())
                .advisors(SessionAdvisors.session(username + ":" + req.conversationId()))
                .call()
                .content();
        return new ChatResponse(answer);
    }
}
