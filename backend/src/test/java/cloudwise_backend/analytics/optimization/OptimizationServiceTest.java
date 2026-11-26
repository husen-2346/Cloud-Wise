package cloudwise_backend.analytics.optimization;

import cloudwise_backend.analytics.anomaly.AnomalyDetectionResult;
import cloudwise_backend.analytics.anomaly.AnomalyEvaluation;
import cloudwise_backend.aws.entity.AwsCostRecord;
import cloudwise_backend.aws.entity.AwsMetricRecord;
import cloudwise_backend.aws.entity.AwsResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OptimizationServiceTest {

    private OptimizationService service;

    @BeforeEach
    void setUp() {
        service = new OptimizationService();
    }

    private AwsResource createResource(String id, String type, String state, String name) {
        AwsResource r = new AwsResource();
        r.setResourceId(id);
        r.setResourceType(type);
        r.setState(state);
        r.setResourceName(name);
        r.setRegion("ap-south-1");
        r.setAvailabilityZone("ap-south-1a");
        return r;
    }

    private AwsMetricRecord createCpuMetric(String resourceId, double value, Instant timestamp, String statistic) {
        AwsMetricRecord m = new AwsMetricRecord();
        m.setResourceId(resourceId);
        m.setMetricName("CPUUtilization");
        m.setStatistic(statistic);
        m.setValue(value);
        m.setUnit("Percent");
        m.setTimestamp(timestamp);
        m.setRegion("ap-south-1");
        return m;
    }

    private AwsCostRecord createCostRecord(LocalDate date, String serviceName, String amount, String currency) {
        AwsCostRecord c = new AwsCostRecord();
        c.setCostDate(date);
        c.setService(serviceName);
        c.setAmount(new BigDecimal(amount));
        c.setCurrency(currency);
        c.setRegion("GLOBAL");
        return c;
    }

    @Test
    @DisplayName("1. Underutilized EC2 with sufficient telemetry produces INVESTIGATION_REQUIRED without false savings")
    void testUnderutilizedEc2WithSufficientTelemetry() {
        AwsResource ec2 = createResource("i-lowcpu001", "EC2", "running", "web-dev");
        Instant base = Instant.parse("2026-11-20T00:00:00Z");

        List<AwsMetricRecord> metrics = new ArrayList<>();
        // 12 AVERAGE datapoints spanning 33 hours (3 hours apart), avg = 2.5%
        for (int i = 0; i < 12; i++) {
            metrics.add(createCpuMetric("i-lowcpu001", 2.5, base.plus(i * 3L, ChronoUnit.HOURS), "AVERAGE"));
        }

        List<OptimizationRecommendation> recs = service.generateRecommendations(
                List.of(ec2), metrics, List.of(), Map.of());

        assertEquals(1, recs.size());
        OptimizationRecommendation rec = recs.get(0);
        assertEquals("i-lowcpu001", rec.resourceId());
        assertEquals("AmazonEC2", rec.service());
        assertEquals(RecommendationCategory.UNDERUTILIZED_COMPUTE, rec.category());
        assertEquals(RecommendationConfidence.INVESTIGATION_REQUIRED, rec.confidence());
        assertEquals(RecommendationPriority.MEDIUM, rec.priority());
        assertNull(rec.estimatedSavings(), "Must not invent savings without pricing and usage model");
        assertNull(rec.currency());
        assertTrue(rec.evidence().contains("12 AVERAGE datapoints"));
        assertTrue(rec.description().contains("investigation signal"));
    }

    @Test
    @DisplayName("2. Insufficient CPU telemetry (too few points or too short time coverage) produces no claim")
    void testInsufficientCpuTelemetryProducesNoClaim() {
        AwsResource ec2Few = createResource("i-few001", "EC2", "running", "api-1");
        AwsResource ec2ShortWindow = createResource("i-short002", "EC2", "running", "api-2");
        Instant base = Instant.parse("2026-11-20T00:00:00Z");

        List<AwsMetricRecord> metrics = new ArrayList<>();
        // Only 2 datapoints for i-few001
        metrics.add(createCpuMetric("i-few001", 1.0, base, "AVERAGE"));
        metrics.add(createCpuMetric("i-few001", 1.5, base.plus(48, ChronoUnit.HOURS), "AVERAGE"));

        // 12 datapoints for i-short002, but spanning only 110 minutes (< 24 hours)
        for (int i = 0; i < 12; i++) {
            metrics.add(createCpuMetric("i-short002", 1.0, base.plus(i * 10L, ChronoUnit.MINUTES), "AVERAGE"));
        }

        List<OptimizationRecommendation> recs = service.generateRecommendations(
                List.of(ec2Few, ec2ShortWindow), metrics, List.of(), Map.of());

        assertTrue(recs.isEmpty(), "Insufficient telemetry must not produce an underutilization claim");
    }

    @Test
    @DisplayName("3. Stopped EC2 produces storage-cost awareness recommendation without automatic deletion")
    void testStoppedEc2WithStorageReminder() {
        AwsResource stoppedEc2 = createResource("i-stopped001", "EC2", "stopped", "batch-worker");

        List<OptimizationRecommendation> recs = service.generateRecommendations(
                List.of(stoppedEc2), List.of(), List.of(), Map.of());

        assertEquals(1, recs.size());
        OptimizationRecommendation rec = recs.get(0);
        assertEquals("i-stopped001", rec.resourceId());
        assertEquals(RecommendationCategory.STOPPED_INSTANCE_STORAGE, rec.category());
        assertEquals(RecommendationConfidence.INVESTIGATION_REQUIRED, rec.confidence());
        assertEquals(RecommendationPriority.LOW, rec.priority());
        assertNull(rec.estimatedSavings());
        assertTrue(rec.description().contains("attached EBS volumes"));
        assertTrue(rec.suggestedAction().contains("snapshot"));
    }

    @Test
    @DisplayName("4. Unattached EBS volume (available) is flagged; attached EBS (in-use) is not")
    void testUnattachedVsAttachedEbsVolumes() {
        AwsResource unattached = createResource("vol-avail001", "EBS", "available", "vol-avail001");
        AwsResource attached = createResource("vol-inuse002", "EBS", "in-use", "vol-inuse002");

        List<OptimizationRecommendation> recs = service.generateRecommendations(
                List.of(unattached, attached), List.of(), List.of(), Map.of());

        assertEquals(1, recs.size());
        OptimizationRecommendation rec = recs.get(0);
        assertEquals("vol-avail001", rec.resourceId());
        assertEquals("AmazonEBS", rec.service());
        assertEquals(RecommendationCategory.UNATTACHED_STORAGE, rec.category());
        assertEquals(RecommendationConfidence.VERIFIED, rec.confidence());
        assertEquals(RecommendationPriority.MEDIUM, rec.priority());
        assertNull(rec.estimatedSavings());
        assertTrue(rec.evidence().contains("available"));
        assertTrue(rec.suggestedAction().contains("snapshot"));
    }

    @Test
    @DisplayName("5. Cost anomaly evaluation produces investigation recommendation without claiming waste")
    void testAnomalyInvestigationRecommendation() {
        AnomalyDetectionResult anomalyResult = new AnomalyDetectionResult(
                LocalDate.of(2026, 11, 20),
                new BigDecimal("120.00"),
                new BigDecimal("20.00"),
                new BigDecimal("2.00"),
                33.725,
                true,
                "HIGH",
                "USD",
                "Daily cost is significantly higher than the historical baseline."
        );
        AnomalyEvaluation evaluatedAnomaly = AnomalyEvaluation.evaluated(anomalyResult);
        AnomalyEvaluation insufficient = AnomalyEvaluation.insufficientData(
                LocalDate.of(2026, 11, 10), 3, 7);

        List<OptimizationRecommendation> recs = service.generateRecommendations(
                List.of(),
                List.of(),
                List.of(),
                Map.of("AmazonEC2", List.of(evaluatedAnomaly, insufficient))
        );

        assertEquals(1, recs.size());
        OptimizationRecommendation rec = recs.get(0);
        assertNull(rec.resourceId());
        assertEquals("AmazonEC2", rec.service());
        assertEquals(RecommendationCategory.COST_ANOMALY_INVESTIGATION, rec.category());
        assertEquals(RecommendationConfidence.VERIFIED, rec.confidence());
        assertEquals(RecommendationPriority.HIGH, rec.priority());
        assertNull(rec.estimatedSavings());
        assertTrue(rec.description().contains("does not by itself prove waste"));
        assertTrue(rec.evidence().contains("120.00 USD"));
    }

    @Test
    @DisplayName("6. Missing cost information is handled cleanly without fabricating savings")
    void testMissingCostInformationHandledGracefully() {
        AwsResource unattached = createResource("vol-orphan", "EBS", "available", "vol-orphan");

        List<OptimizationRecommendation> recs = service.generateRecommendations(
                List.of(unattached), List.of(), List.of(), Map.of());

        assertEquals(1, recs.size());
        assertNull(recs.get(0).estimatedSavings());
        assertNull(recs.get(0).currency());
    }

    @Test
    @DisplayName("7. Currency consistency enforced for cost records and recommendation DTO")
    void testCurrencyConsistencyValidation() {
        AwsCostRecord usd = createCostRecord(LocalDate.of(2026, 11, 1), "AmazonEC2", "10.00", "USD");
        AwsCostRecord eur = createCostRecord(LocalDate.of(2026, 11, 2), "AmazonEC2", "12.00", "EUR");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.generateRecommendations(List.of(), List.of(), List.of(usd, eur), Map.of()));
        assertTrue(ex.getMessage().contains("Mixed currencies detected"));

        // DTO rejects savings without currency or negative savings
        assertThrows(IllegalArgumentException.class, () -> new OptimizationRecommendation(
                "i-1", "AmazonEC2", RecommendationCategory.UNDERUTILIZED_COMPUTE,
                "Title", "Desc", "Reason", "Evidence",
                RecommendationConfidence.INVESTIGATION_REQUIRED, RecommendationPriority.LOW,
                new BigDecimal("10.00"), null, "Action"
        ));
        assertThrows(IllegalArgumentException.class, () -> new OptimizationRecommendation(
                "i-1", "AmazonEC2", RecommendationCategory.UNDERUTILIZED_COMPUTE,
                "Title", "Desc", "Reason", "Evidence",
                RecommendationConfidence.INVESTIGATION_REQUIRED, RecommendationPriority.LOW,
                new BigDecimal("-5.00"), "USD", "Action"
        ));
    }

    @Test
    @DisplayName("8. Null top-level arguments rejected; incomplete metric/resource fields handled safely")
    void testNullAndIncompleteEvidence() {
        assertThrows(IllegalArgumentException.class,
                () -> service.generateRecommendations(null, List.of(), List.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> service.generateRecommendations(List.of(), null, List.of(), Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> service.generateRecommendations(List.of(), List.of(), null, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> service.generateRecommendations(List.of(), List.of(), List.of(), null));

        // Resource with null state + metric with null value/timestamp should not throw
        AwsResource incompleteResource = createResource("i-incomplete", "EC2", null, null);
        AwsMetricRecord incompleteMetric = new AwsMetricRecord();
        incompleteMetric.setResourceId("i-incomplete");
        incompleteMetric.setMetricName("CPUUtilization");
        incompleteMetric.setStatistic("AVERAGE");
        incompleteMetric.setValue(null);
        incompleteMetric.setTimestamp(null);

        List<OptimizationRecommendation> recs = service.generateRecommendations(
                List.of(incompleteResource), List.of(incompleteMetric), List.of(), Map.of());
        assertTrue(recs.isEmpty());
    }

    @Test
    @DisplayName("9. Returned recommendation list is immutable")
    void testImmutableRecommendationList() {
        AwsResource stopped = createResource("i-stop", "EC2", "stopped", "worker");
        List<OptimizationRecommendation> recs = service.generateRecommendations(
                List.of(stopped), List.of(), List.of(), Map.of());

        assertThrows(UnsupportedOperationException.class, () -> recs.add(recs.get(0)));
    }
}
