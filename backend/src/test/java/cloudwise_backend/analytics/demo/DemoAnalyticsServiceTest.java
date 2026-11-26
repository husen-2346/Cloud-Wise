package cloudwise_backend.analytics.demo;

import cloudwise_backend.analytics.anomaly.DailyCostObservation;
import cloudwise_backend.analytics.anomaly.DetectionStatus;
import cloudwise_backend.analytics.forecasting.ForecastMethod;
import cloudwise_backend.analytics.forecasting.ForecastStatus;
import cloudwise_backend.analytics.optimization.OptimizationRecommendation;
import cloudwise_backend.analytics.optimization.RecommendationCategory;
import cloudwise_backend.analytics.optimization.RecommendationConfidence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DemoAnalyticsServiceTest {

    private DemoAnalyticsService service;
    private DemoAnalyticsFixtureProvider fixtureProvider;

    @BeforeEach
    void setUp() {
        fixtureProvider = new DemoAnalyticsFixtureProvider();
        service = new DemoAnalyticsService();
    }

    @Test
    @DisplayName("1. Demo fixture generation is deterministic with 21 days per service, credit adjustment, and 14+ CPU metrics")
    void testDeterministicFixturesAndRequirements() {
        DemoAnalyticsResponse r1 = service.getDemoOverview(ForecastMethod.SEASONAL_NAIVE, 7);
        DemoAnalyticsResponse r2 = service.getDemoOverview(ForecastMethod.SEASONAL_NAIVE, 7);

        assertTrue(r1.demoMode());
        assertEquals("DEMO", r1.dataSource());
        assertTrue(r1.synthetic());
        assertTrue(r1.readOnly());
        assertEquals(DemoAnalyticsFixtureProvider.DEFAULT_END_DATE, r1.referenceDate());
        assertEquals(DemoAnalyticsService.DATA_SOURCE_LABEL, r1.dataSourceLabel());
        assertEquals(DemoAnalyticsService.DISCLAIMER, r1.disclaimer());
        assertEquals("USD", r1.currency());
        assertEquals(r1.totalHistoricalCost(), r2.totalHistoricalCost());
        assertEquals(r1.historicalSeries(), r2.historicalSeries());
        assertEquals(4, r1.historicalSeries().size());
        r1.historicalSeries().forEach(s -> assertEquals(21, s.observations().size()));

        // Verify negative credit/refund adjustment in AWSLambda
        List<DailyCostObservation> lambdaObs = fixtureProvider.getCostObservationsByService().get("AWSLambda");
        assertNotNull(lambdaObs);
        assertTrue(lambdaObs.stream().anyMatch(o -> o.amount().compareTo(BigDecimal.ZERO) < 0),
                "AWSLambda fixture must include a negative credit adjustment");

        // Verify >= 14 CPU datapoints for running demo EC2 instance
        assertTrue(fixtureProvider.getCpuMetrics().size() >= 14);
        assertEquals(84, r1.overview().dataAvailability().costRecordCount());
        assertEquals(4, r1.resources().size());
    }

    @Test
    @DisplayName("2. Real AnomalyDetectionService detects the AmazonEC2 cost spike on synthetic data")
    void testAnomalyDetectionRunsOnFixtures() {
        DemoAnalyticsResponse res = service.getDemoOverview(ForecastMethod.SEASONAL_NAIVE, 7);

        assertEquals(DetectionStatus.EVALUATED, res.overview().anomalies().overallStatus());
        assertTrue(res.overview().anomalies().totalAnomalies() >= 1);

        boolean ec2SpikeDetected = res.overview().anomalies().serviceGroups().stream()
                .filter(g -> "AmazonEC2".equals(g.service()))
                .flatMap(g -> g.evaluations().stream())
                .anyMatch(ev -> ev.isAnomaly()
                        && ev.result() != null
                        && new BigDecimal("185.00").compareTo(ev.result().actualCost()) == 0);

        assertTrue(ec2SpikeDetected, "AmazonEC2 185.00 USD spike should be detected by AnomalyDetectionService");
    }

    @Test
    @DisplayName("3. Both SEASONAL_NAIVE and HOLT_WINTERS_ADDITIVE return forecasts for all 4 services")
    void testBothForecastingAlgorithmsRun() {
        DemoAnalyticsResponse naive = service.getDemoOverview(ForecastMethod.SEASONAL_NAIVE, 14);
        assertEquals(ForecastStatus.FORECASTED, naive.overview().forecast().overallStatus());
        assertEquals(ForecastMethod.SEASONAL_NAIVE, naive.overview().forecast().method());
        assertEquals(4, naive.overview().forecast().serviceGroups().size());
        naive.overview().forecast().serviceGroups().forEach(g -> {
            assertEquals(ForecastStatus.FORECASTED, g.forecast().status());
            assertEquals(14, g.forecast().points().size());
        });

        DemoAnalyticsResponse hw = service.getDemoOverview(ForecastMethod.HOLT_WINTERS_ADDITIVE, 30);
        assertEquals(ForecastStatus.FORECASTED, hw.overview().forecast().overallStatus());
        assertEquals(ForecastMethod.HOLT_WINTERS_ADDITIVE, hw.overview().forecast().method());
        hw.overview().forecast().serviceGroups().forEach(g -> {
            assertEquals(ForecastStatus.FORECASTED, g.forecast().status());
            assertEquals(30, g.forecast().points().size());
        });
    }

    @Test
    @DisplayName("4. Real OptimizationService generates expected recommendations without false savings")
    void testOptimizationRecommendationsGenerated() {
        DemoAnalyticsResponse res = service.getDemoOverview(ForecastMethod.SEASONAL_NAIVE, 7);
        List<OptimizationRecommendation> recs = res.overview().recommendations().recommendations();

        assertEquals("EVALUATED", res.overview().recommendations().evaluationStatus());
        assertTrue(recs.stream().anyMatch(r ->
                r.category() == RecommendationCategory.UNDERUTILIZED_COMPUTE
                        && "i-demo-ec2-001".equals(r.resourceId())
                        && r.confidence() == RecommendationConfidence.INVESTIGATION_REQUIRED));
        assertTrue(recs.stream().anyMatch(r ->
                r.category() == RecommendationCategory.STOPPED_INSTANCE_STORAGE
                        && "i-demo-ec2-002".equals(r.resourceId())));
        assertTrue(recs.stream().anyMatch(r ->
                r.category() == RecommendationCategory.UNATTACHED_STORAGE
                        && "vol-demo-ebs-001".equals(r.resourceId())
                        && r.confidence() == RecommendationConfidence.VERIFIED));
        assertTrue(recs.stream().anyMatch(r ->
                r.category() == RecommendationCategory.COST_ANOMALY_INVESTIGATION
                        && "AmazonEC2".equals(r.service())));
        assertFalse(recs.stream().anyMatch(r -> "vol-demo-ebs-002".equals(r.resourceId())),
                "in-use EBS volume must not be flagged as unattached");
        recs.forEach(r -> assertNull(r.estimatedSavings(), "Demo mode must not invent savings"));
    }

    @Test
    @DisplayName("5. Invalid forecast horizon returns 400 BAD_REQUEST")
    void testInvalidHorizonRejected() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getDemoOverview(ForecastMethod.SEASONAL_NAIVE, 0));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    @DisplayName("6. Strict isolation: DemoAnalyticsService has zero repository or AWS SDK dependencies")
    void testNoRepositoryOrAwsSdkDependencies() {
        for (Field f : DemoAnalyticsService.class.getDeclaredFields()) {
            String typeName = f.getType().getName();
            assertFalse(typeName.contains("Repository"), "Must not depend on JPA repositories: " + typeName);
            assertFalse(typeName.startsWith("software.amazon.awssdk"), "Must not depend on AWS SDK: " + typeName);
        }
    }
}
