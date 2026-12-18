package dev.saul.agent.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.ai.session.SessionService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Needs Docker. The session list must never show another user's sessions, even with look-alike usernames.
@Testcontainers
class ChatHistoryTest {

    @Container
    static final PostgreSQLContainer DB = new PostgreSQLContainer("pgvector/pgvector:pg17");

    @Test
    void listsOnlyTheUsersOwnSessions() {
        var dataSource = new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        new ResourceDatabasePopulator(
                        new ClassPathResource("org/springframework/ai/session/jdbc/schema-postgresql.sql"))
                .execute(dataSource);
        var jdbc = JdbcClient.create(dataSource);
        for (String id : new String[] {"employee:mine", "employee2:other", "employeeX:other", "employe_:other"}) {
            jdbc.sql("insert into ai_session (id, created_at, metadata) values (:id, now(), '{}')")
                    .param("id", id)
                    .update();
        }
        jdbc.sql("""
                        insert into ai_session_event (id, session_id, "timestamp", message_type, message_content,
                                                      payload, metadata)
                        values ('e1', 'employee:mine', now(), 'USER', 'Where is ORD-1042?', '{}', '{}')""").update();

        var history = new ChatHistory(jdbc, mock(SessionService.class));

        assertThat(history.list("employee")).singleElement().satisfies(s -> {
            assertThat(s.conversationId()).isEqualTo("mine");
            assertThat(s.title()).isEqualTo("Where is ORD-1042?");
        });
        assertThat(history.list("employe_"))
                .extracting(ChatHistory.SessionSummary::conversationId)
                .containsExactly("other");
    }
}
