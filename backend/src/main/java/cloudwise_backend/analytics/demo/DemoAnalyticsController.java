package cloudwise_backend.analytics.demo;

import cloudwise_backend.analytics.forecasting.ForecastMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * JWT-protected REST endpoint for isolated Demo Mode analytics.
 * Never accesses PostgreSQL AWS tables or live AWS APIs.
 */
@RestController
@RequestMapping("/api/analytics/demo")
public class DemoAnalyticsController {

    private final DemoAnalyticsService demoAnalyticsService;

    public DemoAnalyticsController(DemoAnalyticsService demoAnalyticsService) {
        this.demoAnalyticsService = demoAnalyticsService;
    }

    @GetMapping("/overview")
    public ResponseEntity<DemoAnalyticsResponse> getDemoOverview(
            @RequestParam(defaultValue = "SEASONAL_NAIVE") ForecastMethod forecastMethod,
            @RequestParam(defaultValue = "7") int horizonDays,
            Authentication authentication) {

        if (authentication == null || authentication.getName() == null || authentication.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }

        return ResponseEntity.ok(demoAnalyticsService.getDemoOverview(forecastMethod, horizonDays));
    }
}
