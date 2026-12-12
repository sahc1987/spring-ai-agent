package dev.saul.agent.rag;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Needs Docker. Real pgvector, fake embeddings: counts how often "Ollama" would be called.
@Testcontainers
class PolicyIngestionTest {

    @Container
    static final PostgreSQLContainer DB = new PostgreSQLContainer("pgvector/pgvector:pg17");

    final AtomicInteger embeddingCalls = new AtomicInteger();

    final EmbeddingModel fakeEmbeddings = new EmbeddingModel() {
        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            embeddingCalls.incrementAndGet();
            return new EmbeddingResponse(IntStream.range(
                            0, request.getInstructions().size())
                    .mapToObj(i -> new Embedding(new float[] {1, 0, 0}, i))
                    .toList());
        }

        @Override
        public float[] embed(Document document) {
            embeddingCalls.incrementAndGet();
            return new float[] {1, 0, 0};
        }
    };

    @Test
    void embedsOnlyWhatChangedAndForgetsRemovedFiles(@TempDir Path dir) throws Exception {
        var dataSource = new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        var store = PgVectorStore.builder(new JdbcTemplate(dataSource), fakeEmbeddings)
                .dimensions(3)
                .initializeSchema(true)
                .build();
        store.afterPropertiesSet();
        var jdbc = JdbcClient.create(dataSource);
        var ingestion = new PolicyIngestion(store, jdbc, dir.toString());
        Path refunds = dir.resolve("refunds.md");

        Files.writeString(
                refunds, "# Refunds\n\nIntro.\n\n## Time limit\n\n30 days.\n\n## How much\n\nUp to the total.\n");
        ingestion.ingest();
        assertThat(sections(jdbc)).containsExactlyInAnyOrder("Time limit", "How much");
        assertThat(text(jdbc, "Time limit")).isEqualTo("Refunds - Time limit\n\n30 days.");

        int callsAfterFirst = embeddingCalls.get();
        ingestion.ingest();
        assertThat(embeddingCalls.get()).as("unchanged file: no embeddings").isEqualTo(callsAfterFirst);

        Files.writeString(refunds, "# Refunds\n\n## Time limit\n\n60 days.\n");
        ingestion.ingest();
        assertThat(sections(jdbc)).containsExactly("Time limit");
        assertThat(text(jdbc, "Time limit")).endsWith("60 days.");

        Files.writeString(dir.resolve("returns.md"), "# Returns\n\n## Window\n\n30 days.\n");
        Files.delete(refunds);
        ingestion.ingest();
        assertThat(sections(jdbc)).containsExactly("Window");
    }

    private static List<String> sections(JdbcClient jdbc) {
        return jdbc.sql("select metadata->>'section' from vector_store")
                .query(String.class)
                .list();
    }

    private static String text(JdbcClient jdbc, String section) {
        return jdbc.sql("select content from vector_store where metadata->>'section' = :section")
                .param("section", section)
                .query(String.class)
                .single();
    }
}
