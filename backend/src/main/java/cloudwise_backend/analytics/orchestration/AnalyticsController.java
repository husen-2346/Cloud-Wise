package cloudwise_backend.analytics.orchestration;

import cloudwise_backend.analytics.forecasting.ForecastMethod;
import cloudwise_backend.analytics.orchestration.dto.AnalyticsOverviewResponse;
import cloudwise_backend.analytics.orchestration.dto.AnomalyOverviewResponse;
import cloudwise_backend.analytics.orchestration.dto.ForecastOverviewResponse;
import cloudwise_backend.analytics.orchestration.dto.RecommendationsOverviewResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * REST API exposing deterministic CloudWise analytics (anomalies, forecasts, recommendations)
 * backed by persisted PostgreSQL data and strict JWT + account ownership isolation.
 */
@RestController
@RequestMapping("/api/analytics/connections")
public class AnalyticsController {

    private final AnalyticsOrchestrationService orchestrationService;

    public AnalyticsController(AnalyticsOrchestrationService orchestrationService) {
        this.orchestrationService = orchestrationService;
    }

    @GetMapping("/{connectionId}/overview")
    public ResponseEntity<AnalyticsOverviewResponse> getOverview(
            @PathVariable Long connectionId,
            @RequestParam(defaultValue = "SEASONAL_NAIVE") ForecastMethod forecastMethod,
            @RequestParam(defaultValue = "7") int horizonDays,
            Authentication authentication) {

        String userEmail = requireAuthenticatedEmail(authentication);
        return ResponseEntity.ok(
                orchestrationService.getOverview(connectionId, userEmail, forecastMethod, horizonDays));
    }

    @GetMapping("/{connectionId}/anomalies")
    public ResponseEntity<AnomalyOverviewResponse> getAnomalies(
            @PathVariable Long connectionId,
            Authentication authentication) {

        String userEmail = requireAuthenticatedEmail(authentication);
        return ResponseEntity.ok(orchestrationService.getAnomalies(connectionId, userEmail));
    }

    @GetMapping("/{connectionId}/forecast")
    public ResponseEntity<ForecastOverviewResponse> getForecast(
            @PathVariable Long connectionId,
            @RequestParam(defaultValue = "SEASONAL_NAIVE") ForecastMethod method,
            @RequestParam(defaultValue = "7") int horizonDays,
            Authentication authentication) {

        String userEmail = requireAuthenticatedEmail(authentication);
        return ResponseEntity.ok(
                orchestrationService.getForecast(connectionId, userEmail, method, horizonDays));
    }

    @GetMapping("/{connectionId}/recommendations")
    public ResponseEntity<RecommendationsOverviewResponse> getRecommendations(
            @PathVariable Long connectionId,
            Authentication authentication) {

        String userEmail = requireAuthenticatedEmail(authentication);
        return ResponseEntity.ok(orchestrationService.getRecommendations(connectionId, userEmail));
    }

    private static String requireAuthenticatedEmail(Authentication authentication) {
        if (authentication == null || authentication.getName() == null || authentication.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }
        return authentication.getName();
    }
}
