package dev.saul.agent.chat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Reads a user's own chat sessions. Session ids are always "<username>:<conversationId>", built on the server. */
@Service
class ChatHistory {

    record SessionSummary(String conversationId, String title, OffsetDateTime createdAt) {}

    record ChatMessage(String role, String text, Instant at) {}

    static final int MAX_SESSIONS = 50;

    private final JdbcClient jdbc;
    private final SessionService sessions;

    ChatHistory(JdbcClient jdbc, SessionService sessions) {
        this.jdbc = jdbc;
        this.sessions = sessions;
    }

    /** Most recent first; the title is the first user message. */
    List<SessionSummary> list(String username) {
        String prefix = username + ":";
        // An exact prefix comparison, not LIKE, so "_" or "%" in a username can't match someone else's sessions.
        return jdbc.sql("""
                        select substring(s.id from length(:prefix) + 1) as conversation_id,
                               coalesce((select left(e.message_content, 80) from ai_session_event e
                                         where e.session_id = s.id and e.message_type = 'USER' and not e.synthetic
                                         order by e.seq limit 1), '') as title,
                               s.created_at at time zone 'UTC' as created_at
                        from ai_session s
                        where left(s.id, length(:prefix)) = :prefix
                        order by s.created_at desc
                        limit :max""")
                .param("prefix", prefix)
                .param("max", MAX_SESSIONS)
                .query(SessionSummary.class)
                .list();
    }

    /** The user and agent messages of one of the user's sessions, oldest first. Empty if it doesn't exist. */
    List<ChatMessage> messages(String username, String conversationId) {
        String id = username + ":" + conversationId;
        if (sessions.findById(id) == null) {
            return List.of();
        }
        return sessions.getEvents(id).stream()
                .filter(e -> e.hasMessage() && !e.isSynthetic())
                .filter(e -> e.getMessageType() == MessageType.USER || e.getMessageType() == MessageType.ASSISTANT)
                .filter(e -> e.getMessage().getText() != null
                        && !e.getMessage().getText().isBlank()) // tool-call steps
                .map(ChatHistory::toMessage)
                .toList();
    }

    private static ChatMessage toMessage(SessionEvent e) {
        String role = e.getMessageType() == MessageType.USER ? "user" : "agent";
        return new ChatMessage(role, e.getMessage().getText(), e.getTimestamp());
    }
}
