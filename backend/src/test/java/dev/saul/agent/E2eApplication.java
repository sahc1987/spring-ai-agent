package dev.saul.agent;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The backend Playwright runs against: a fresh Postgres with the demo seed, a scripted chat model and fake embeddings,
 * so E2E runs never call Anthropic or Ollama and always start from the same data. Needs Docker. Started by
 * frontend/playwright.config.ts with {@code ./mvnw spring-boot:test-run} (profile e2e, port 8091).
 */
public class E2eApplication {

    public static void main(String[] args) {
        // ponytail: Testcontainers' Ryuk removes the container when this JVM exits
        var db = new PostgreSQLContainer("pgvector/pgvector:pg17");
        db.start();
        String[] dbArgs = {
            "--spring.datasource.url=" + db.getJdbcUrl(),
            "--spring.datasource.username=" + db.getUsername(),
            "--spring.datasource.password=" + db.getPassword()
        };
        SpringApplication.from(AgentApplication::main)
                .with(Stubs.class)
                .withAdditionalProfiles("e2e")
                .run(concat(args, dbArgs));
    }

    private static String[] concat(String[] a, String[] b) {
        String[] all = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, all, a.length, b.length);
        return all;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Stubs {

        static final Pattern ORDER = Pattern.compile("ORD-\\d{4,6}", Pattern.CASE_INSENSITIVE);

        /**
         * Asks for one tool per user turn and then echoes the tool result. The order number comes from the latest user
         * message that has one, so a follow-up without a number only works if session memory kept the earlier turn.
         */
        @Bean
        ChatModel scriptedChat() {
            return new ChatModel() {
                @Override
                public ChatResponse call(Prompt prompt) {
                    return answer(prompt.getInstructions());
                }

                /** Without tool-calling options ChatClient doesn't attach the @Tool callbacks. */
                @Override
                public ChatOptions getOptions() {
                    return ToolCallingChatOptions.builder().build();
                }
            };
        }

        private static ChatResponse answer(List<Message> messages) {
            if (messages.getLast() instanceof ToolResponseMessage tool) {
                var result = tool.getResponses().getFirst();
                return reply(AssistantMessage.builder()
                        .content(result.name() + ": " + result.responseData())
                        .build());
            }
            String order = messages.reversed().stream()
                    .filter(m -> m.getMessageType() == MessageType.USER)
                    .map(m -> ORDER.matcher(m.getText()))
                    .filter(Matcher::find)
                    .map(Matcher::group)
                    .findFirst()
                    .orElse(null);
            if (order == null) {
                return reply(new AssistantMessage("Which order number?"));
            }
            boolean refund =
                    messages.getLast().getText().toLowerCase(Locale.ROOT).contains("refund");
            var call = refund
                    ? new AssistantMessage.ToolCall(
                            UUID.randomUUID().toString(),
                            "function",
                            "requestRefund",
                            "{\"orderNumber\":\"%s\",\"amount\":10.00,\"reason\":\"Package arrived damaged\"}"
                                    .formatted(order))
                    : new AssistantMessage.ToolCall(
                            UUID.randomUUID().toString(),
                            "function",
                            "getOrderStatus",
                            "{\"orderNumber\":\"%s\"}".formatted(order));
            return reply(AssistantMessage.builder().toolCalls(List.of(call)).build());
        }

        private static ChatResponse reply(AssistantMessage message) {
            return new ChatResponse(List.of(new Generation(message)));
        }

        /** Same vector for every text: policy ingestion works, search order is meaningless (no E2E flow uses it). */
        @Bean
        EmbeddingModel fakeEmbeddings() {
            float[] vector = new float[768];
            Arrays.fill(vector, 1f);
            return new EmbeddingModel() {
                @Override
                public EmbeddingResponse call(EmbeddingRequest request) {
                    var texts = request.getInstructions();
                    return new EmbeddingResponse(java.util.stream.IntStream.range(0, texts.size())
                            .mapToObj(i -> new Embedding(vector, i))
                            .toList());
                }

                @Override
                public float[] embed(Document document) {
                    return vector;
                }
            };
        }
    }
}
