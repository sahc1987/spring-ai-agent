package dev.saul.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;

import dev.saul.agent.tools.RefundTools;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.tool.observation.ToolCallingObservationContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs eval/questions.json against the real Claude model and the demo seed, and fails below a 90% pass rate. Costs a
 * few cents, so it only runs with {@code ./mvnw test -Dgroups=eval}. Needs Docker and ANTHROPIC_API_KEY in .env.
 */
@Tag("eval")
@SpringBootTest
@Testcontainers
class AgentEvalTest {

    static final double PASS_RATE = 0.9;
    static final File QUESTIONS = new File("../eval/questions.json"); // Maven runs in backend/

    record EvalSet(List<Case> cases) {}

    record Case(
            String id,
            List<String> turns,
            List<String> expectTools,
            List<String> forbidTools,
            List<String> mustContain,
            List<String> mustNotContain) {}

    @Container
    static final PostgreSQLContainer DB = new PostgreSQLContainer("pgvector/pgvector:pg17");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DB::getJdbcUrl);
        registry.add("spring.datasource.username", DB::getUsername);
        registry.add("spring.datasource.password", DB::getPassword);
    }

    /** Tool names the model called, recorded from Spring AI's tool-calling observations. */
    static final List<String> TOOL_CALLS = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class RecordToolCalls {
        @Bean
        ObservationHandler<ToolCallingObservationContext> toolCallRecorder() {
            return new ObservationHandler<>() {
                @Override
                public boolean supportsContext(Observation.Context context) {
                    return context instanceof ToolCallingObservationContext;
                }

                @Override
                public void onStart(ToolCallingObservationContext context) {
                    TOOL_CALLS.add(context.getToolDefinition().name());
                }
            };
        }
    }

    @Autowired
    ChatClient agent;

    @Test
    void passesAtLeastNinetyPercent() {
        List<Case> cases =
                JsonMapper.builder().build().readValue(QUESTIONS, EvalSet.class).cases();
        List<String> failures = new ArrayList<>();
        for (Case c : cases) {
            String problem = run(c);
            System.out.printf("EVAL %-30s %s%n", c.id(), problem == null ? "PASS" : "FAIL  " + problem);
            if (problem != null) {
                failures.add(c.id());
            }
        }
        double rate = (cases.size() - failures.size()) / (double) cases.size();
        System.out.printf("EVAL score: %d/%d = %.0f%%%n", cases.size() - failures.size(), cases.size(), rate * 100);
        assertThat(rate).as("eval pass rate, failed: %s", failures).isGreaterThanOrEqualTo(PASS_RATE);
    }

    /** Returns null when the case passes, otherwise what went wrong. */
    private String run(Case c) {
        TOOL_CALLS.clear();
        String conversation = "employee:eval-" + c.id() + "-" + UUID.randomUUID();
        String answer = "";
        for (String turn : c.turns()) {
            // The same call ChatController makes, as the demo employee
            answer = agent.prompt()
                    .user(turn)
                    .toolContext(Map.of(RefundTools.USERNAME, "employee"))
                    .advisors(SessionAdvisors.session(conversation))
                    .call()
                    .content();
        }
        String text = answer == null ? "" : answer.toLowerCase(Locale.ROOT);
        for (String tool : orEmpty(c.expectTools())) {
            if (!TOOL_CALLS.contains(tool)) {
                return "did not call " + tool + " (called " + TOOL_CALLS + ")";
            }
        }
        for (String tool : orEmpty(c.forbidTools())) {
            if (TOOL_CALLS.contains(tool)) {
                return "called forbidden " + tool;
            }
        }
        for (String fact : orEmpty(c.mustContain())) {
            if (!containsAny(text, fact)) {
                return "answer lacks \"" + fact + "\": " + oneLine(answer);
            }
        }
        for (String fact : orEmpty(c.mustNotContain())) {
            if (containsAny(text, fact)) {
                return "answer contains \"" + fact + "\": " + oneLine(answer);
            }
        }
        return null;
    }

    private static boolean containsAny(String text, String alternatives) {
        for (String option : alternatives.split("\\|")) {
            if (text.contains(option.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static List<String> orEmpty(List<String> list) {
        return list == null ? List.of() : list;
    }

    private static String oneLine(String answer) {
        String flat = answer == null ? "" : answer.replaceAll("\\s+", " ");
        return flat.length() > 160 ? flat.substring(0, 160) + "..." : flat;
    }
}
