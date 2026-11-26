package cloudwise_backend.analytics.orchestration;

import cloudwise_backend.analytics.anomaly.DetectionStatus;
import cloudwise_backend.analytics.forecasting.ForecastMethod;
import cloudwise_backend.analytics.forecasting.ForecastStatus;
import cloudwise_backend.analytics.orchestration.dto.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AnalyticsControllerTest {

    @Test
    @DisplayName("Controller derives user from Authentication and returns 200 OK for all endpoints")
    void testEndpointsDelegateWithAuthenticatedUser() {
        AnalyticsOrchestrationService orchestrationService = mock(AnalyticsOrchestrationService.class);
        AnalyticsController controller = new AnalyticsController(orchestrationService);
        Authentication auth = new UsernamePasswordAuthenticationToken("alice@example.com", "n/a", List.of());

        DataAvailabilitySummary availability = new DataAvailabilitySummary(
                false, 0, 0, false, 0, false, 0, "No data");
        AnomalyOverviewResponse anomalyResp = new AnomalyOverviewResponse(
                1L, "123456789012", Instant.now(), DetectionStatus.INSUFFICIENT_DATA, 0, availability, List.of(), "No data");
        ForecastOverviewResponse forecastResp = new ForecastOverviewResponse(
                1L, "123456789012", Instant.now(), ForecastStatus.INSUFFICIENT_DATA, ForecastMethod.SEASONAL_NAIVE, 7, availability, List.of(), "No data");
        RecommendationsOverviewResponse recResp = new RecommendationsOverviewResponse(
                1L, "123456789012", Instant.now(), "INSUFFICIENT_DATA", availability, List.of(), "No data");
        AnalyticsOverviewResponse overviewResp = new AnalyticsOverviewResponse(
                1L, "123456789012", Instant.now(), availability, anomalyResp, forecastResp, recResp);

        when(orchestrationService.getOverview(1L, "alice@example.com", ForecastMethod.SEASONAL_NAIVE, 7))
                .thenReturn(overviewResp);
        when(orchestrationService.getAnomalies(1L, "alice@example.com"))
                .thenReturn(anomalyResp);
        when(orchestrationService.getForecast(1L, "alice@example.com", ForecastMethod.HOLT_WINTERS_ADDITIVE, 14))
                .thenReturn(forecastResp);
        when(orchestrationService.getRecommendations(1L, "alice@example.com"))
                .thenReturn(recResp);

        ResponseEntity<AnalyticsOverviewResponse> r1 = controller.getOverview(1L, ForecastMethod.SEASONAL_NAIVE, 7, auth);
        ResponseEntity<AnomalyOverviewResponse> r2 = controller.getAnomalies(1L, auth);
        ResponseEntity<ForecastOverviewResponse> r3 = controller.getForecast(1L, ForecastMethod.HOLT_WINTERS_ADDITIVE, 14, auth);
        ResponseEntity<RecommendationsOverviewResponse> r4 = controller.getRecommendations(1L, auth);

        assertEquals(HttpStatus.OK, r1.getStatusCode());
        assertEquals(overviewResp, r1.getBody());
        assertEquals(HttpStatus.OK, r2.getStatusCode());
        assertEquals(anomalyResp, r2.getBody());
        assertEquals(HttpStatus.OK, r3.getStatusCode());
        assertEquals(forecastResp, r3.getBody());
        assertEquals(HttpStatus.OK, r4.getStatusCode());
        assertEquals(recResp, r4.getBody());
    }

    @Test
    @DisplayName("Controller rejects missing authentication with 401 UNAUTHORIZED")
    void testMissingAuthenticationReturns401() {
        AnalyticsOrchestrationService orchestrationService = mock(AnalyticsOrchestrationService.class);
        AnalyticsController controller = new AnalyticsController(orchestrationService);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.getOverview(1L, ForecastMethod.SEASONAL_NAIVE, 7, null));

        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        verifyNoInteractions(orchestrationService);
    }
}
