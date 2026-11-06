package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.campus.market.service.DatabaseAnalyticsRecorder;
import com.campus.market.service.OperationsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@TestPropertySource(properties = "app.analytics.enabled=false")
class AnalyticsDisabledTest extends AbstractIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired DatabaseAnalyticsRecorder analytics;
    @Autowired OperationsService operations;

    @Test
    void disabledRecordingWritesNothingAndReportsRealHistory() throws Exception {
        var item = onSaleItem(newUser("seller"), newCategory("书"), "书", "12.00");
        jdbc.update("INSERT INTO analytics_events(event,item_id) VALUES ('item.browse',?)", item.getId());
        mvc.perform(post("/api/analytics/events").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"event\":\"item.detail\",\"itemId\":" + item.getId() + "}"))
                .andExpect(status().isNoContent());
        // Shape validation stays enabled; item lookup and writes are skipped.
        mvc.perform(post("/api/analytics/events").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"event\":\"item.detail\",\"itemId\":999999}"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/analytics/events").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"event\":\"payment.succeeded\",\"itemId\":1}"))
                .andExpect(status().isBadRequest());
        var buyer = newUser("buyer");
        var order = place(buyer.getId(), item.getId());
        assertThat(orderService.pay(buyer.getId(), order.getId()).succeeded()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analytics_events", Long.class)).isEqualTo(1L);
        assertThat(analytics.enabled()).isFalse();
        var report = operations.report(null, null, null);
        assertThat(report.enabled()).isFalse();
        assertThat(report.totals().browse()).isEqualTo(1);
        assertThat(report.totals().order()).isZero();
        assertThat(report.totals().payment()).isZero();
    }
}
