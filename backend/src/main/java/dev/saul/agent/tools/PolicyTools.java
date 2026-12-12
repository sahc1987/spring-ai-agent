package dev.saul.agent.tools;

import java.util.List;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;

// ponytail: a tool instead of a QuestionAnswerAdvisor, so only policy questions pay for an embedding and a search.
@Component
public class PolicyTools {

    public record PolicySection(String policy, String section, String text) {}

    static final int MAX_QUERY = 300;
    static final int TOP_K = 4;

    private final VectorStore store;

    PolicyTools(VectorStore store) {
        this.store = store;
    }

    @Tool(description = """
            Search the store's policy documents: refunds, damaged packages, shipping delays and returns. Use it \
            for any question about what the store allows or how to handle a case. Answer only from the returned \
            sections and name the policy you used. If none of them answers the question, say the policies \
            don't cover it.""")
    public List<PolicySection> searchPolicies(
            @ToolParam(description = "What to look up, in English, for example 'refund for a damaged package'")
                    String query) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Say what to look up in the policies.");
        }
        if (query.length() > MAX_QUERY) {
            throw new IllegalArgumentException("Keep the search under " + MAX_QUERY + " characters.");
        }
        return store
                .similaritySearch(
                        SearchRequest.builder().query(query.strip()).topK(TOP_K).build())
                .stream()
                .map(d -> new PolicySection(
                        String.valueOf(d.getMetadata().get("source")),
                        String.valueOf(d.getMetadata().get("section")),
                        d.getText()))
                .toList();
    }
}
