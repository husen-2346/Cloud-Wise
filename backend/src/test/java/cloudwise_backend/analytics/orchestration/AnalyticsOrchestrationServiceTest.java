package cloudwise_backend.analytics.orchestration;

import cloudwise_backend.analytics.anomaly.DetectionStatus;
import cloudwise_backend.analytics.forecasting.ForecastMethod;
import cloudwise_backend.analytics.forecasting.ForecastStatus;
import cloudwise_backend.analytics.orchestration.dto.AnalyticsOverviewResponse;
import cloudwise_backend.analytics.orchestration.dto.AnomalyOverviewResponse;
import cloudwise_backend.analytics.orchestration.dto.ForecastOverviewResponse;
import cloudwise_backend.analytics.orchestration.dto.RecommendationsOverviewResponse;
import cloudwise_backend.auth.entity.User;
import cloudwise_backend.auth.repository.UserRepository;
import cloudwise_backend.aws.entity.AwsConnection;
import cloudwise_backend.aws.entity.AwsCostRecord;
import cloudwise_backend.aws.entity.AwsMetricRecord;
import cloudwise_backend.aws.entity.AwsResource;
import cloudwise_backend.aws.repository.AwsConnectionRepository;
import cloudwise_backend.aws.repository.AwsCostRecordRepository;
import cloudwise_backend.aws.repository.AwsMetricRecordRepository;
import cloudwise_backend.aws.repository.AwsResourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnalyticsOrchestrationServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private AwsConnectionRepository connectionRepository;
    @Mock
    private AwsCostRecordRepository costRecordRepository;
    @Mock
    private AwsResourceRepository resourceRepository;
    @Mock
    private AwsMetricRecordRepository metricRecordRepository;

    private AnalyticsOrchestrationService service;

    @BeforeEach
    void setUp() {
        service = new AnalyticsOrchestrationService(
                userRepository,
                connectionRepository,
                costRecordRepository,
                resourceRepository,
                metricRecordRepository
        );
    }

    private User createUser(Long id, String email) throws Exception {
        User u = new User();
        Field idField = User.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(u, id);
        u.setEmail(email);
        return u;
    }

    private AwsConnection createConnection(Long id, User user, String accountId, String status) throws Exception {
        AwsConnection c = new AwsConnection();
        Field idField = AwsConnection.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(c, id);
        c.setUser(user);
        c.setAccountId(accountId);
        c.setStatus(status);
        return c;
    }

    private AwsCostRecord costRecord(LocalDate date, String serviceName, String amount, String currency) {
        AwsCostRecord r = new AwsCostRecord();
        r.setCostDate(date);
        r.setService(serviceName);
        r.setAmount(new BigDecimal(amount));
        r.setCurrency(currency);
        r.setRegion("GLOBAL");
        return r;
    }

    private AwsResource resource(String id, String type, String state, String name) {
        AwsResource r = new AwsResource();
        r.setResourceId(id);
        r.setResourceType(type);
        r.setState(state);
        r.setResourceName(name);
        r.setRegion("ap-south-1");
        r.setAvailabilityZone("ap-south-1a");
        return r;
    }

    private AwsMetricRecord cpuMetric(String resourceId, double value, Instant ts) {
        AwsMetricRecord m = new AwsMetricRecord();
        m.setResourceId(resourceId);
        m.setMetricName("CPUUtilization");
        m.setStatistic("AVERAGE");
        m.setValue(value);
        m.setUnit("Percent");
        m.setTimestamp(ts);
        m.setRegion("ap-south-1");
        return m;
    }

    @Test
    @DisplayName("1. Rejects connection belonging to another user (404)")
    void testRejectsAnotherUsersConnection() throws Exception {
        User user = createUser(1L, "alice@example.com");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(connectionRepository.findByIdAndUserId(99L, 1L)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getOverview(99L, "alice@example.com", ForecastMethod.SEASONAL_NAIVE, 7));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        verifyNoInteractions(costRecordRepository, resourceRepository, metricRecordRepository);
    }

    @Test
    @DisplayName("2. Rejects non-CONNECTED account (400)")
    void testRejectsNonConnectedAccount() throws Exception {
        User user = createUser(1L, "alice@example.com");
        AwsConnection pending = createConnection(10L, user, "111122223333", "PENDING");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(connectionRepository.findByIdAndUserId(10L, 1L)).thenReturn(Optional.of(pending));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getAnomalies(10L, "alice@example.com"));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verifyNoInteractions(costRecordRepository, resourceRepository, metricRecordRepository);
    }

    @Test
    @DisplayName("3. Empty cost history, resources, and metrics returns INSUFFICIENT_DATA cleanly")
    void testEmptyDataReturnsInsufficientData() throws Exception {
        User user = createUser(1L, "alice@example.com");
        AwsConnection conn = createConnection(10L, user, "111122223333", "CONNECTED");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(connectionRepository.findByIdAndUserId(10L, 1L)).thenReturn(Optional.of(conn));
        when(costRecordRepository.findAllByConnectionId(10L)).thenReturn(List.of());
        when(resourceRepository.findAllByConnectionId(10L)).thenReturn(List.of());
        when(metricRecordRepository.findAllByConnectionId(10L)).thenReturn(List.of());

        AnalyticsOverviewResponse overview = service.getOverview(
                10L, "alice@example.com", ForecastMethod.SEASONAL_NAIVE, 7);

        assertEquals(10L, overview.connectionId());
        assertEquals("111122223333", overview.accountId());
        assertFalse(overview.dataAvailability().hasCostData());
        assertFalse(overview.dataAvailability().hasResourceInventory());
        assertFalse(overview.dataAvailability().hasMetricTelemetry());
        assertEquals(DetectionStatus.INSUFFICIENT_DATA, overview.anomalies().overallStatus());
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, overview.forecast().overallStatus());
        assertEquals("INSUFFICIENT_DATA", overview.recommendations().evaluationStatus());
        assertTrue(overview.recommendations().recommendations().isEmpty());
    }

    @Test
    @DisplayName("4. Distinguishes empty recommendations (EVALUATED) from INSUFFICIENT_DATA")
    void testEvaluatedWithZeroRecommendations() throws Exception {
        User user = createUser(1L, "alice@example.com");
        AwsConnection conn = createConnection(10L, user, "111122223333", "CONNECTED");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(connectionRepository.findByIdAndUserId(10L, 1L)).thenReturn(Optional.of(conn));
        when(costRecordRepository.findAllByConnectionId(10L)).thenReturn(List.of());
        when(resourceRepository.findAllByConnectionId(10L)).thenReturn(
                List.of(resource("vol-1", "EBS", "in-use", "data-vol")));
        when(metricRecordRepository.findAllByConnectionId(10L)).thenReturn(List.of());

        RecommendationsOverviewResponse recs = service.getRecommendations(10L, "alice@example.com");
        assertEquals("EVALUATED", recs.evaluationStatus());
        assertTrue(recs.recommendations().isEmpty());
    }

    @Test
    @DisplayName("5. Partitions cost records by (service, currency) and combines all three engines")
    void testServiceCurrencyPartitioningAndCombinedAnalytics() throws Exception {
        User user = createUser(1L, "alice@example.com");
        AwsConnection conn = createConnection(10L, user, "111122223333", "CONNECTED");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(connectionRepository.findByIdAndUserId(10L, 1L)).thenReturn(Optional.of(conn));

        LocalDate start = LocalDate.of(2026, 11, 1);
        List<AwsCostRecord> costs = new ArrayList<>();
        // Group 1: AmazonEC2 (USD) — 14 normal baseline days (non-zero MAD) + 1 spike day
        String[] normalWeek = {"10.00", "10.50", "11.00", "10.20", "10.80", "10.30", "10.70"};
        for (int i = 0; i < 14; i++) {
            costs.add(costRecord(start.plusDays(i), "AmazonEC2", normalWeek[i % 7], "USD"));
        }
        costs.add(costRecord(start.plusDays(14), "AmazonEC2", "150.00", "USD"));

        // Group 2: AmazonS3 (EUR) — only 3 days (insufficient for anomaly & forecast)
        costs.add(costRecord(start, "AmazonS3", "2.00", "EUR"));
        costs.add(costRecord(start.plusDays(1), "AmazonS3", "2.10", "EUR"));
        costs.add(costRecord(start.plusDays(2), "AmazonS3", "2.20", "EUR"));

        when(costRecordRepository.findAllByConnectionId(10L)).thenReturn(costs);
        when(resourceRepository.findAllByConnectionId(10L)).thenReturn(List.of(
                resource("vol-unattached", "EBS", "available", "orphan-vol"),
                resource("i-idle", "EC2", "running", "idle-worker")
        ));

        Instant baseTs = Instant.parse("2026-11-20T00:00:00Z");
        List<AwsMetricRecord> metrics = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            metrics.add(cpuMetric("i-idle", 2.0, baseTs.plus(i * 3L, ChronoUnit.HOURS)));
        }
        when(metricRecordRepository.findAllByConnectionId(10L)).thenReturn(metrics);

        AnalyticsOverviewResponse overview = service.getOverview(
                10L, "alice@example.com", ForecastMethod.SEASONAL_NAIVE, 7);

        // Data availability & strict repository query scoping
        assertEquals(2, overview.dataAvailability().distinctServiceGroups());
        assertEquals(18, overview.dataAvailability().costRecordCount());
        verify(costRecordRepository).findAllByConnectionId(10L);
        verify(resourceRepository).findAllByConnectionId(10L);
        verify(metricRecordRepository).findAllByConnectionId(10L);

        // Anomalies: EC2 evaluated with 1 anomaly; S3 insufficient data
        AnomalyOverviewResponse anomalies = overview.anomalies();
        assertEquals(DetectionStatus.EVALUATED, anomalies.overallStatus());
        assertEquals(1, anomalies.totalAnomalies());
        assertEquals(2, anomalies.serviceGroups().size());
        assertEquals("AmazonEC2", anomalies.serviceGroups().get(0).service());
        assertEquals("USD", anomalies.serviceGroups().get(0).currency());
        assertEquals(DetectionStatus.EVALUATED, anomalies.serviceGroups().get(0).status());
        assertEquals("AmazonS3", anomalies.serviceGroups().get(1).service());
        assertEquals("EUR", anomalies.serviceGroups().get(1).currency());
        assertEquals(DetectionStatus.INSUFFICIENT_DATA, anomalies.serviceGroups().get(1).status());

        // Forecast: EC2 forecasted (7 points); S3 insufficient data
        ForecastOverviewResponse forecast = overview.forecast();
        assertEquals(ForecastStatus.FORECASTED, forecast.overallStatus());
        assertEquals(ForecastStatus.FORECASTED, forecast.serviceGroups().get(0).forecast().status());
        assertEquals(7, forecast.serviceGroups().get(0).forecast().points().size());
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, forecast.serviceGroups().get(1).forecast().status());

        // Recommendations: 1 unattached EBS + 1 underutilized EC2 + 1 EC2 cost anomaly = 3
        RecommendationsOverviewResponse recs = overview.recommendations();
        assertEquals("EVALUATED", recs.evaluationStatus());
        assertEquals(3, recs.recommendations().size());
    }

    @Test
    @DisplayName("6. Missing dates in cost history do not get zero-filled; Holt-Winters returns INSUFFICIENT_DATA")
    void testMissingDatesNotZeroFilled() throws Exception {
        User user = createUser(1L, "alice@example.com");
        AwsConnection conn = createConnection(10L, user, "111122223333", "CONNECTED");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));
        when(connectionRepository.findByIdAndUserId(10L, 1L)).thenReturn(Optional.of(conn));

        LocalDate start = LocalDate.of(2026, 11, 1);
        List<AwsCostRecord> gapped = new ArrayList<>();
        // 14 records across 15 days (Nov 5 missing)
        for (int i = 0; i < 15; i++) {
            if (i == 4) {
                continue;
            }
            gapped.add(costRecord(start.plusDays(i), "AmazonEC2", "10.00", "USD"));
        }
        when(costRecordRepository.findAllByConnectionId(10L)).thenReturn(gapped);
        when(resourceRepository.findAllByConnectionId(10L)).thenReturn(List.of());
        when(metricRecordRepository.findAllByConnectionId(10L)).thenReturn(List.of());

        ForecastOverviewResponse forecast = service.getForecast(
                10L, "alice@example.com", ForecastMethod.HOLT_WINTERS_ADDITIVE, 7);

        assertEquals(ForecastStatus.INSUFFICIENT_DATA, forecast.overallStatus());
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, forecast.serviceGroups().get(0).forecast().status());
    }
}
