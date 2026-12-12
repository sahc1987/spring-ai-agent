package dev.saul.agent.rag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Loads docs/policies/*.md into pgvector on startup, one document per "## " section. A file is embedded again only when
 * its content hash changed, so an unchanged start makes no Ollama calls.
 */
@Component
public class PolicyIngestion {

    private static final Log log = LogFactory.getLog(PolicyIngestion.class);
    private static final FilterExpressionBuilder FILTER = new FilterExpressionBuilder();

    private final VectorStore store;
    private final JdbcClient jdbc;
    private final Path dir;

    public PolicyIngestion(
            VectorStore store,
            JdbcClient jdbc,
            @Value("${policies.dir:../docs/policies}") String dir) { // cwd is backend/
        this.store = store;
        this.jdbc = jdbc;
        this.dir = Path.of(dir); // a String, because Spring resolves a Path @Value as a resource
    }

    @EventListener(ApplicationReadyEvent.class)
    public void ingest() {
        List<Object> sources = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file :
                    files.filter(f -> f.toString().endsWith(".md")).sorted().toList()) {
                sources.add(file.getFileName().toString());
                ingest(file);
            }
            if (!sources.isEmpty()) { // a policy file that was removed loses its vectors too
                store.delete(FILTER.nin("source", sources).build());
            }
        } catch (IOException | RuntimeException e) {
            // Orders and refunds still work without policies; the next start retries.
            log.warn("Policy ingestion failed: " + e.getMessage());
        }
    }

    private void ingest(Path file) throws IOException {
        String source = file.getFileName().toString();
        String text = Files.readString(file);
        String hash = sha256(text);
        boolean unchanged = jdbc.sql("""
                        select exists (select 1 from vector_store
                                       where metadata->>'source' = :source and metadata->>'hash' = :hash)""")
                .param("source", source)
                .param("hash", hash)
                .query(Boolean.class)
                .single();
        if (unchanged) {
            return;
        }
        List<Document> sections = sections(text, source, hash);
        // Add the new version before removing the old one, so a failure never leaves the policy missing.
        store.add(sections);
        store.delete(
                FILTER.and(FILTER.eq("source", source), FILTER.ne("hash", hash)).build());
        log.info("Ingested policy " + source + " (" + sections.size() + " sections)");
    }

    /** One document per "## " section, prefixed with the policy title so each chunk makes sense alone. */
    static List<Document> sections(String text, String source, String hash) {
        String title = text.lines()
                .filter(l -> l.startsWith("# "))
                .findFirst()
                .map(l -> l.substring(2).strip())
                .orElse(source);
        List<Document> docs = new ArrayList<>();
        String[] parts = text.split("(?m)^## ");
        for (int i = 1; i < parts.length; i++) { // parts[0] is the title and intro
            String section = parts[i].lines().findFirst().orElse("").strip();
            String body = parts[i].substring(parts[i].indexOf('\n') + 1).strip();
            docs.add(new Document(
                    title + " - " + section + "\n\n" + body,
                    Map.of("source", source, "section", section, "hash", hash)));
        }
        return docs;
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every JVM has SHA-256
        }
    }
}
