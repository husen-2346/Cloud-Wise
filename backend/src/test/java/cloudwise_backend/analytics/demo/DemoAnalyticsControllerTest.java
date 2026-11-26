package cloudwise_backend.analytics.demo;

import cloudwise_backend.analytics.forecasting.ForecastMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DemoAnalyticsControllerTest {

    @Test
    @DisplayName("1. Demo endpoint requires authentication (401 when missing)")
    void testRequiresAuthentication() {
        DemoAnalyticsController controller = new DemoAnalyticsController(new DemoAnalyticsService());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.getDemoOverview(ForecastMethod.SEASONAL_NAIVE, 7, null));
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
    }

    @Test
    @DisplayName("2. Demo endpoint returns 200 OK with synthetic metadata when authenticated")
    void testReturnsDemoOverviewWhenAuthenticated() {
        DemoAnalyticsController controller = new DemoAnalyticsController(new DemoAnalyticsService());
        Authentication auth = new UsernamePasswordAuthenticationToken("demo@example.com", "n/a", List.of());

        ResponseEntity<DemoAnalyticsResponse> response =
                controller.getDemoOverview(ForecastMethod.HOLT_WINTERS_ADDITIVE, 7, auth);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().demoMode());
        assertEquals("DEMO", response.getBody().dataSource());
        assertTrue(response.getBody().synthetic());
        assertTrue(response.getBody().readOnly());
        assertEquals(DemoAnalyticsFixtureProvider.DEFAULT_END_DATE, response.getBody().referenceDate());
    }

    @Test
    @DisplayName("3. MockMvc verifies 400 Bad Request on invalid forecastMethod and invalid horizonDays")
    void testInvalidQueryParamsReturn400() throws Exception {
        DemoAnalyticsController controller = new DemoAnalyticsController(new DemoAnalyticsService());
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        Authentication auth = new UsernamePasswordAuthenticationToken("demo@example.com", "n/a", List.of());

        mockMvc.perform(get("/api/analytics/demo/overview")
                        .param("forecastMethod", "INVALID_METHOD")
                        .principal(auth))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/analytics/demo/overview")
                        .param("horizonDays", "0")
                        .principal(auth))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/analytics/demo/overview")
                        .param("forecastMethod", "SEASONAL_NAIVE")
                        .param("horizonDays", "7")
                        .principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demoMode").value(true))
                .andExpect(jsonPath("$.dataSource").value("DEMO"))
                .andExpect(jsonPath("$.synthetic").value(true))
                .andExpect(jsonPath("$.readOnly").value(true));
    }
}
