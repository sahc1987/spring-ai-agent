package dev.saul.agent.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

class PolicyToolsTest {

    final VectorStore store = mock(VectorStore.class);
    final PolicyTools tools = new PolicyTools(store);

    @Test
    void rejectsEmptyOrLongQueriesBeforeSearching() {
        assertThatThrownBy(() -> tools.searchPolicies(" ")).hasMessageContaining("look up");
        assertThatThrownBy(() -> tools.searchPolicies("x".repeat(301))).hasMessageContaining("300");
        verifyNoInteractions(store);
    }

    @Test
    void returnsPolicyAndSectionWithTheText() {
        when(store.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(new Document(
                        "Damaged packages - Reporting damage\n\nWithin 48 hours.",
                        Map.of("source", "damaged-packages.md", "section", "Reporting damage"))));
        assertThat(tools.searchPolicies("damaged package"))
                .containsExactly(new PolicyTools.PolicySection(
                        "damaged-packages.md",
                        "Reporting damage",
                        "Damaged packages - Reporting damage\n\nWithin 48 hours."));
    }
}
