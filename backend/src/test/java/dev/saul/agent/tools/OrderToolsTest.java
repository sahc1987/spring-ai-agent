package dev.saul.agent.tools;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.saul.agent.order.OrderService;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OrderToolsTest {

    final OrderService orders = mock(OrderService.class);
    final OrderTools tools = new OrderTools(orders);

    @Test
    void rejectsBadOrderNumbersBeforeQuerying() {
        for (String bad : new String[] {null, "", "1042", "ORD-12", "ORD-1042; drop table orders"}) {
            assertThatThrownBy(() -> tools.getOrderStatus(bad)).hasMessageContaining("ORD-1042");
        }
        verifyNoInteractions(orders);
    }

    @Test
    void normalizesAndReportsNotFound() {
        when(orders.findByOrderNumber("ORD-9999")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> tools.getOrderStatus(" ord-9999 ")).hasMessage("Order ORD-9999 not found.");
    }

    @Test
    void checksTheLimit() {
        assertThatThrownBy(() -> tools.listLateOrders(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tools.listLateOrders(51)).isInstanceOf(IllegalArgumentException.class);
        tools.listLateOrders(null);
        verify(orders).findLate(OrderTools.DEFAULT_LATE_RESULTS);
    }
}
