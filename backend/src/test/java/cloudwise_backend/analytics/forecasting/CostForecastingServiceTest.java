package cloudwise_backend.analytics.forecasting;

import cloudwise_backend.analytics.anomaly.DailyCostObservation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CostForecastingServiceTest {

    private CostForecastingService service;
    private ForecastConfig defaultConfig;

    @BeforeEach
    void setUp() {
        service = new CostForecastingService();
        defaultConfig = new ForecastConfig();
    }

    private List<DailyCostObservation> createSeries(
            LocalDate startDate,
            String currency,
            String... amounts) {
        List<DailyCostObservation> list = new ArrayList<>(amounts.length);
        for (int i = 0; i < amounts.length; i++) {
            list.add(new DailyCostObservation(
                    startDate.plusDays(i),
                    new BigDecimal(amounts[i]),
                    currency
            ));
        }
        return list;
    }

    // -------------------------------------------------------------------------
    // Seasonal Naive tests
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("1. Correct 7-day Seasonal Naive predictions and output dates/currency")
    void testSeasonalNaive7DayPredictions() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = createSeries(
                start, "USD",
                "10.00", "12.50", "11.00", "13.25", "15.00", "8.50", "7.00"
        );

        ForecastResult result = service.forecast(observations, ForecastMethod.SEASONAL_NAIVE, defaultConfig);

        assertEquals(ForecastStatus.FORECASTED, result.status());
        assertEquals(ForecastMethod.SEASONAL_NAIVE, result.method());
        assertEquals("USD", result.currency());
        assertEquals(7, result.points().size());

        for (int i = 0; i < 7; i++) {
            ForecastPoint point = result.points().get(i);
            assertEquals(start.plusDays(7 + i), point.date());
            assertEquals("USD", point.currency());
            assertEquals(0, observations.get(i).amount().compareTo(point.predictedCost()));
        }
    }

    @Test
    @DisplayName("2. Multiple forecast horizons (3-day and 14-day repeating weekly cycle)")
    void testSeasonalNaiveMultipleHorizons() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        String[] week = {"10.00", "20.00", "30.00", "40.00", "50.00", "60.00", "70.00"};
        List<DailyCostObservation> observations = createSeries(start, "INR", week);

        ForecastResult threeDay = service.forecast(
                observations, ForecastMethod.SEASONAL_NAIVE, new ForecastConfig(3));
        assertEquals(ForecastStatus.FORECASTED, threeDay.status());
        assertEquals(3, threeDay.points().size());
        assertEquals(LocalDate.of(2026, 11, 8), threeDay.points().get(0).date());
        assertEquals(0, new BigDecimal("10.00").compareTo(threeDay.points().get(0).predictedCost()));
        assertEquals(0, new BigDecimal("30.00").compareTo(threeDay.points().get(2).predictedCost()));

        ForecastResult fourteenDay = service.forecast(
                observations, ForecastMethod.SEASONAL_NAIVE, new ForecastConfig(14));
        assertEquals(ForecastStatus.FORECASTED, fourteenDay.status());
        assertEquals(14, fourteenDay.points().size());
        // Day 8 and Day 15 both map to Day 1 ("10.00")
        assertEquals(0, new BigDecimal("10.00").compareTo(fourteenDay.points().get(0).predictedCost()));
        assertEquals(0, new BigDecimal("10.00").compareTo(fourteenDay.points().get(7).predictedCost()));
        // Day 14 and Day 21 both map to Day 7 ("70.00")
        assertEquals(0, new BigDecimal("70.00").compareTo(fourteenDay.points().get(6).predictedCost()));
        assertEquals(0, new BigDecimal("70.00").compareTo(fourteenDay.points().get(13).predictedCost()));
        assertEquals("INR", fourteenDay.points().get(13).currency());
    }

    @Test
    @DisplayName("3. Insufficient history returns INSUFFICIENT_DATA without fabricating predictions")
    void testSeasonalNaiveInsufficientHistory() {
        ForecastResult emptyResult = service.forecast(List.of(), ForecastMethod.SEASONAL_NAIVE);
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, emptyResult.status());
        assertTrue(emptyResult.points().isEmpty());

        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> sixDays = createSeries(
                start, "USD", "10.00", "11.00", "12.00", "13.00", "14.00", "15.00");

        ForecastResult shortResult = service.forecast(sixDays, ForecastMethod.SEASONAL_NAIVE);
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, shortResult.status());
        assertEquals("USD", shortResult.currency());
        assertTrue(shortResult.points().isEmpty());
        assertTrue(shortResult.message().contains("minimum required is 7"));
    }

    @Test
    @DisplayName("4. Missing dates in latest seasonal cycle are not zero-filled")
    void testSeasonalNaiveMissingDatesInCycle() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = new ArrayList<>();
        // 7 observations spanning 8 calendar days (Nov 4 is missing)
        for (int i = 0; i < 8; i++) {
            if (i == 3) {
                continue;
            }
            observations.add(new DailyCostObservation(
                    start.plusDays(i), new BigDecimal("25.00"), "USD"));
        }

        ForecastResult result = service.forecast(observations, ForecastMethod.SEASONAL_NAIVE);
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, result.status());
        assertTrue(result.points().isEmpty());
        assertTrue(result.message().contains("2026-11-04"));
    }

    @Test
    @DisplayName("5. Duplicate dates throw IllegalArgumentException")
    void testDuplicateDatesRejected() {
        LocalDate d = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = List.of(
                new DailyCostObservation(d, new BigDecimal("10.00"), "USD"),
                new DailyCostObservation(d, new BigDecimal("12.00"), "USD")
        );

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.forecast(observations, ForecastMethod.SEASONAL_NAIVE));
        assertTrue(ex.getMessage().contains("Duplicate observation date"));
    }

    @Test
    @DisplayName("6. Mixed currencies throw IllegalArgumentException")
    void testMixedCurrenciesRejected() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = List.of(
                new DailyCostObservation(start, new BigDecimal("10.00"), "USD"),
                new DailyCostObservation(start.plusDays(1), new BigDecimal("12.00"), "EUR")
        );

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.forecast(observations, ForecastMethod.SEASONAL_NAIVE));
        assertTrue(ex.getMessage().contains("Mixed currencies detected"));
    }

    @Test
    @DisplayName("7. Zero-cost observations are preserved accurately")
    void testZeroCostObservationsPreserved() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = createSeries(
                start, "USD", "0.00", "0.00", "0.00", "0.00", "0.00", "0.00", "0.00");

        ForecastResult result = service.forecast(observations, ForecastMethod.SEASONAL_NAIVE);
        assertEquals(ForecastStatus.FORECASTED, result.status());
        assertEquals(7, result.points().size());
        for (ForecastPoint point : result.points()) {
            assertEquals(0, BigDecimal.ZERO.compareTo(point.predictedCost()));
        }
    }

    @Test
    @DisplayName("8. Negative costs and refunds are preserved in Seasonal Naive")
    void testNegativeCostsPreservedSeasonalNaive() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = createSeries(
                start, "USD", "-5.00", "10.00", "-2.50", "0.00", "15.00", "-1.00", "4.00");

        ForecastResult result = service.forecast(observations, ForecastMethod.SEASONAL_NAIVE);
        assertEquals(ForecastStatus.FORECASTED, result.status());
        assertEquals(0, new BigDecimal("-5.00").compareTo(result.points().get(0).predictedCost()));
        assertEquals(0, new BigDecimal("-2.50").compareTo(result.points().get(2).predictedCost()));
        assertEquals(0, new BigDecimal("-1.00").compareTo(result.points().get(5).predictedCost()));
    }

    @Test
    @DisplayName("9. Invalid configuration and null arguments throw IllegalArgumentException")
    void testInvalidConfigAndNullInputs() {
        assertThrows(IllegalArgumentException.class, () -> new ForecastConfig(0));
        assertThrows(IllegalArgumentException.class, () -> new ForecastConfig(-3));
        assertThrows(IllegalArgumentException.class, () -> new ForecastConfig(7, 1, 0.3, 0.1, 0.2));
        assertThrows(IllegalArgumentException.class, () -> new ForecastConfig(7, 7, Double.NaN, 0.1, 0.2));
        assertThrows(IllegalArgumentException.class, () -> new ForecastConfig(7, 7, -0.1, 0.1, 0.2));
        assertThrows(IllegalArgumentException.class, () -> new ForecastConfig(7, 7, 0.3, 1.1, 0.2));
        assertThrows(IllegalArgumentException.class, () -> new ForecastConfig(7, 7, 0.3, 0.1, Double.POSITIVE_INFINITY));

        assertThrows(IllegalArgumentException.class,
                () -> service.forecast(null, ForecastMethod.SEASONAL_NAIVE));
        assertThrows(IllegalArgumentException.class,
                () -> service.forecast(List.of(), null));
        assertThrows(IllegalArgumentException.class,
                () -> service.forecast(List.of(), ForecastMethod.SEASONAL_NAIVE, null));
    }

    @Test
    @DisplayName("10. Deterministic output for identical input and immutable result list")
    void testDeterministicAndImmutableOutput() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> ordered = createSeries(
                start, "USD",
                "10.00", "12.00", "14.00", "11.00", "13.00", "9.00", "8.00",
                "10.50", "12.50", "14.50", "11.50", "13.50", "9.50", "8.50"
        );
        List<DailyCostObservation> reversed = new ArrayList<>(ordered);
        Collections.reverse(reversed);

        ForecastResult r1 = service.forecast(ordered, ForecastMethod.SEASONAL_NAIVE);
        ForecastResult r2 = service.forecast(reversed, ForecastMethod.SEASONAL_NAIVE);

        assertEquals(r1.points(), r2.points());
        assertThrows(UnsupportedOperationException.class,
                () -> r1.points().add(new ForecastPoint(start.plusDays(30), BigDecimal.ONE, "USD")));
    }

    // -------------------------------------------------------------------------
    // Additive Holt-Winters tests
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("11. Holt-Winters requires 2 complete seasonal cycles (14 days) and contiguous dates")
    void testHoltWintersInsufficientHistoryAndMissingDates() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> thirteenDays = createSeries(
                start, "USD",
                "10", "10", "10", "10", "10", "10", "10",
                "10", "10", "10", "10", "10", "10"
        );

        ForecastResult shortResult = service.forecast(thirteenDays, ForecastMethod.HOLT_WINTERS_ADDITIVE);
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, shortResult.status());
        assertTrue(shortResult.points().isEmpty());
        assertTrue(shortResult.message().contains("minimum required is 14"));

        // 14 observations with a gap on day 5
        List<DailyCostObservation> gapped = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            if (i == 4) {
                continue;
            }
            gapped.add(new DailyCostObservation(start.plusDays(i), new BigDecimal("10.00"), "USD"));
        }
        ForecastResult gappedResult = service.forecast(gapped, ForecastMethod.HOLT_WINTERS_ADDITIVE);
        assertEquals(ForecastStatus.INSUFFICIENT_DATA, gappedResult.status());
        assertTrue(gappedResult.message().contains("missing dates are not zero-filled"));
    }

    @Test
    @DisplayName("12. Holt-Winters reproduces stable weekly seasonal pattern accurately")
    void testHoltWintersStableSeasonalData() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        // 2 identical weekly cycles: mean = 20, zero trend, pure additive seasonality
        String[] twoWeeks = {
                "20.00", "22.00", "24.00", "21.00", "19.00", "17.00", "17.00",
                "20.00", "22.00", "24.00", "21.00", "19.00", "17.00", "17.00"
        };
        List<DailyCostObservation> observations = createSeries(start, "USD", twoWeeks);

        ForecastResult result = service.forecast(observations, ForecastMethod.HOLT_WINTERS_ADDITIVE);

        assertEquals(ForecastStatus.FORECASTED, result.status());
        assertEquals(ForecastMethod.HOLT_WINTERS_ADDITIVE, result.method());
        assertEquals(7, result.points().size());

        BigDecimal[] expected = {
                new BigDecimal("20.00"), new BigDecimal("22.00"), new BigDecimal("24.00"),
                new BigDecimal("21.00"), new BigDecimal("19.00"), new BigDecimal("17.00"),
                new BigDecimal("17.00")
        };
        for (int i = 0; i < 7; i++) {
            ForecastPoint point = result.points().get(i);
            assertEquals(start.plusDays(14 + i), point.date());
            assertEquals("USD", point.currency());
            assertTrue(expected[i].subtract(point.predictedCost()).abs().compareTo(new BigDecimal("0.001")) < 0,
                    "Day " + i + " expected " + expected[i] + " but got " + point.predictedCost());
        }
    }

    @Test
    @DisplayName("13. Holt-Winters captures linear trend with additive seasonality")
    void testHoltWintersTrendAndSeasonality() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        // y_t = 10 + 2*t + s_{t mod 7}, where s = {+3, -1, 0, +2, -2, -1, -1} (sum = 0)
        int[] season = {3, -1, 0, 2, -2, -1, -1};
        List<DailyCostObservation> observations = new ArrayList<>(14);
        for (int t = 0; t < 14; t++) {
            int val = 10 + 2 * t + season[t % 7];
            observations.add(new DailyCostObservation(start.plusDays(t), BigDecimal.valueOf(val), "USD"));
        }

        ForecastResult result = service.forecast(observations, ForecastMethod.HOLT_WINTERS_ADDITIVE);
        assertEquals(ForecastStatus.FORECASTED, result.status());
        assertEquals(7, result.points().size());

        for (int h = 0; h < 7; h++) {
            int t = 14 + h;
            BigDecimal expected = BigDecimal.valueOf(10 + 2 * t + season[t % 7]);
            BigDecimal actual = result.points().get(h).predictedCost();
            assertTrue(expected.subtract(actual).abs().compareTo(new BigDecimal("0.01")) < 0,
                    "At step t=" + t + " expected " + expected + " but got " + actual);
        }
    }

    @Test
    @DisplayName("14. Holt-Winters handles zero and negative costs/refunds natively")
    void testHoltWintersNegativeValuesSupported() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        // Pure negative credit baseline: -10.00 every day
        List<DailyCostObservation> observations = createSeries(
                start, "USD",
                "-10.00", "-10.00", "-10.00", "-10.00", "-10.00", "-10.00", "-10.00",
                "-10.00", "-10.00", "-10.00", "-10.00", "-10.00", "-10.00", "-10.00"
        );

        ForecastResult result = service.forecast(observations, ForecastMethod.HOLT_WINTERS_ADDITIVE);
        assertEquals(ForecastStatus.FORECASTED, result.status());
        for (ForecastPoint point : result.points()) {
            assertTrue(point.predictedCost().subtract(new BigDecimal("-10.00")).abs()
                    .compareTo(new BigDecimal("0.001")) < 0);
        }
    }
}
