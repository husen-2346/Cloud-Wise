package cloudwise_backend.analytics.anomaly;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnomalyDetectionServiceTest {

    private AnomalyDetectionService service;
    private AnomalyDetectionConfig defaultConfig;

    @BeforeEach
    void setUp() {
        service = new AnomalyDetectionService();
        defaultConfig = new AnomalyDetectionConfig(); // 14 baseline days, 7 min obs, threshold 3.5, relTol 0.01
    }

    private DailyCostObservation createObs(String dateStr, String amountStr, String currency) {
        return new DailyCostObservation(LocalDate.parse(dateStr), new BigDecimal(amountStr), currency);
    }

    private List<DailyCostObservation> createBaseline(LocalDate startDate, int count, String amountStr, String currency) {
        List<DailyCostObservation> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add(new DailyCostObservation(startDate.plusDays(i), new BigDecimal(amountStr), currency));
        }
        return list;
    }

    @Test
    @DisplayName("1. Normal daily cost within baseline variance")
    void testNormalDailyCost() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = new ArrayList<>();
        // 14 baseline days with slight variations around 10.00
        String[] amounts = {"10.00", "10.20", "9.80", "10.10", "10.30", "9.90", "10.00",
                "10.10", "9.70", "10.40", "10.00", "10.20", "9.90", "10.10"};
        for (int i = 0; i < amounts.length; i++) {
            observations.add(new DailyCostObservation(start.plusDays(i), new BigDecimal(amounts[i]), "USD"));
        }
        // Day 15 observation: 10.15 USD (within normal range)
        DailyCostObservation day15 = new DailyCostObservation(start.plusDays(14), new BigDecimal("10.15"), "USD");
        observations.add(day15);

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(14);

        assertEquals(DetectionStatus.EVALUATED, eval.status());
        assertNotNull(eval.result());
        assertFalse(eval.isAnomaly());
        assertEquals("NORMAL", eval.result().severity());
        assertNotNull(eval.result().modifiedZScore());
        assertEquals(0, new BigDecimal("10.05").compareTo(eval.result().historicalMedian()));
        assertTrue(eval.result().message().contains("within the expected historical baseline"));
    }

    @Test
    @DisplayName("2. Significant upward anomaly")
    void testSignificantUpwardAnomaly() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            // stable amounts 10.00 and 11.00
            String amt = (i % 2 == 0) ? "10.00" : "11.00";
            observations.add(new DailyCostObservation(start.plusDays(i), new BigDecimal(amt), "USD"));
        }
        // Day 15 spike: 150.00 USD
        DailyCostObservation spike = new DailyCostObservation(start.plusDays(14), new BigDecimal("150.00"), "USD");
        observations.add(spike);

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(14);

        assertEquals(DetectionStatus.EVALUATED, eval.status());
        assertTrue(eval.isAnomaly());
        assertNotNull(eval.result().modifiedZScore());
        assertTrue(eval.result().modifiedZScore() > defaultConfig.modifiedZScoreThreshold());
        assertEquals("HIGH", eval.result().severity());
        assertTrue(eval.result().message().contains("significantly higher than the historical baseline"));
    }

    @Test
    @DisplayName("3. Significant downward anomaly")
    void testSignificantDownwardAnomaly() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            String amt = (i % 2 == 0) ? "100.00" : "105.00";
            observations.add(new DailyCostObservation(start.plusDays(i), new BigDecimal(amt), "USD"));
        }
        // Day 15 drops to 5.00 USD
        DailyCostObservation drop = new DailyCostObservation(start.plusDays(14), new BigDecimal("5.00"), "USD");
        observations.add(drop);

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(14);

        assertEquals(DetectionStatus.EVALUATED, eval.status());
        assertTrue(eval.isAnomaly());
        assertNotNull(eval.result().modifiedZScore());
        assertTrue(eval.result().modifiedZScore() < -defaultConfig.modifiedZScoreThreshold());
        assertTrue(eval.result().message().contains("significantly lower than the historical baseline"));
    }

    @Test
    @DisplayName("4. MAD = 0 with a small deviation within tolerance (modifiedZScore is null)")
    void testZeroMadSmallDeviation() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        // 14 identical observations of 10.00 USD -> MAD = 0, Median = 10.00
        List<DailyCostObservation> observations = createBaseline(start, 14, "10.00", "USD");
        // Relative tolerance = 10.00 * 0.01 = 0.10 USD. Absolute = 0.01 USD. Final tolerance = 0.10 USD.
        // Difference is 0.05 USD <= 0.10 USD -> NOT an anomaly
        DailyCostObservation target = new DailyCostObservation(start.plusDays(14), new BigDecimal("10.05"), "USD");
        observations.add(target);

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(14);

        assertEquals(DetectionStatus.EVALUATED, eval.status());
        assertFalse(eval.isAnomaly());
        assertEquals("NORMAL", eval.result().severity());
        assertNull(eval.result().modifiedZScore(), "Modified Z-score must be null when MAD = 0");
        assertEquals(0, BigDecimal.ZERO.compareTo(eval.result().mad()));
        assertTrue(eval.result().message().contains("zero-MAD tolerance fallback applied"));
    }

    @Test
    @DisplayName("5. MAD = 0 with a large deviation exceeding tolerance (modifiedZScore is null)")
    void testZeroMadLargeDeviation() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = createBaseline(start, 14, "10.00", "USD");
        // Day 15 jumps to 15.00 USD -> diff is 5.00 > 0.10 final tolerance -> ANOMALY
        DailyCostObservation target = new DailyCostObservation(start.plusDays(14), new BigDecimal("15.00"), "USD");
        observations.add(target);

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(14);

        assertEquals(DetectionStatus.EVALUATED, eval.status());
        assertTrue(eval.isAnomaly());
        assertEquals("HIGH", eval.result().severity());
        assertNull(eval.result().modifiedZScore(), "Modified Z-score must be null when MAD = 0");
        assertTrue(eval.result().message().contains("zero-MAD tolerance fallback applied"));
    }

    @Test
    @DisplayName("6. Insufficient historical observations (less than minimum required)")
    void testInsufficientHistoricalObservations() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        // Only 5 observations prior to target date (minimum required is 7)
        List<DailyCostObservation> observations = createBaseline(start, 5, "25.00", "USD");
        DailyCostObservation target = new DailyCostObservation(start.plusDays(5), new BigDecimal("50.00"), "USD");
        observations.add(target);

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(5);

        assertEquals(DetectionStatus.INSUFFICIENT_DATA, eval.status());
        assertTrue(eval.getResult().isEmpty());
        assertFalse(eval.isAnomaly());
        assertTrue(eval.message().contains("Insufficient historical baseline"));
        assertTrue(eval.message().contains("found 5 valid observations, minimum required is 7"));
    }

    @Test
    @DisplayName("7. Unsorted observations are handled without mutating caller list")
    void testUnsortedObservations() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> sortedList = createBaseline(start, 14, "10.00", "USD");
        sortedList.add(new DailyCostObservation(start.plusDays(14), new BigDecimal("100.00"), "USD"));

        List<DailyCostObservation> shuffled = new ArrayList<>(sortedList);
        Collections.reverse(shuffled);

        List<AnomalyEvaluation> results = service.analyze(shuffled, defaultConfig);

        assertEquals(start.plusDays(14), shuffled.get(0).date());
        assertEquals(15, results.size());
        assertEquals(start, results.get(0).date());
        assertEquals(start.plusDays(14), results.get(14).date());
        assertTrue(results.get(14).isAnomaly());
    }

    @Test
    @DisplayName("8. Missing calendar dates within window without inserting zeros")
    void testMissingDatesHandledCorrectly() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = new ArrayList<>();
        for (int i = 0; i < 14; i += 2) {
            observations.add(new DailyCostObservation(start.plusDays(i), new BigDecimal("20.00"), "USD"));
        }
        assertEquals(7, observations.size());

        DailyCostObservation target = new DailyCostObservation(start.plusDays(14), new BigDecimal("20.00"), "USD");
        observations.add(target);

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(results.size() - 1);

        assertEquals(DetectionStatus.EVALUATED, eval.status());
        assertFalse(eval.isAnomaly());
        assertEquals(0, new BigDecimal("20.00").compareTo(eval.result().historicalMedian()));
    }

    @Test
    @DisplayName("9. Duplicate dates throw IllegalArgumentException")
    void testDuplicateDatesReject() {
        List<DailyCostObservation> observations = List.of(
                createObs("2026-11-01", "10.00", "USD"),
                createObs("2026-11-01", "12.00", "USD")
        );
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.analyze(observations, defaultConfig));
        assertTrue(ex.getMessage().contains("Duplicate observation date detected"));
    }

    @Test
    @DisplayName("10. Different currencies throw IllegalArgumentException")
    void testDifferentCurrenciesReject() {
        List<DailyCostObservation> observations = List.of(
                createObs("2026-11-01", "10.00", "USD"),
                createObs("2026-11-02", "12.00", "EUR")
        );
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.analyze(observations, defaultConfig));
        assertTrue(ex.getMessage().contains("Mixed currencies detected"));
    }

    @Test
    @DisplayName("11. Negative costs from credits/refunds handled properly")
    void testNegativeCostsSupported() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = new ArrayList<>();
        // Baseline with negative credit adjustments having non-zero variance (MAD > 0)
        String[] amounts = {"-10.00", "-15.00", "-20.00", "-12.00", "-25.00", "-18.00", "-14.00",
                "-22.00", "-16.00", "-30.00", "-11.00", "-19.00", "-21.00", "-17.00"};
        for (int i = 0; i < amounts.length; i++) {
            observations.add(new DailyCostObservation(start.plusDays(i), new BigDecimal(amounts[i]), "USD"));
        }
        // Target is an even larger negative credit: -150.00 USD
        DailyCostObservation hugeCredit = new DailyCostObservation(start.plusDays(14), new BigDecimal("-150.00"), "USD");
        observations.add(hugeCredit);

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(14);

        assertEquals(DetectionStatus.EVALUATED, eval.status());
        assertTrue(eval.isAnomaly());
        assertNotNull(eval.result().modifiedZScore());
        assertTrue(eval.result().modifiedZScore() < -defaultConfig.modifiedZScoreThreshold());
        assertTrue(eval.result().historicalMedian().compareTo(BigDecimal.ZERO) < 0);
    }

    @Test
    @DisplayName("12. Zero historical median with free tier service (modifiedZScore is null when MAD = 0)")
    void testZeroHistoricalMedian() {
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> observations = createBaseline(start, 14, "0.00", "USD");

        // Small noise under absolute currency tolerance (0.01 USD for USD): 0.005 -> NOT anomaly
        DailyCostObservation noise = new DailyCostObservation(start.plusDays(14), new BigDecimal("0.005"), "USD");
        AnomalyEvaluation evalNoise = service.evaluateObservation(noise, observations, defaultConfig);
        assertEquals(DetectionStatus.EVALUATED, evalNoise.status());
        assertFalse(evalNoise.isAnomaly());
        assertNull(evalNoise.result().modifiedZScore(), "Modified Z-score must be null when MAD = 0");
        assertTrue(evalNoise.result().message().contains("zero-MAD tolerance fallback applied"));

        // Substantial cost spike after free tier exhaustion: 25.00 USD -> ANOMALY
        DailyCostObservation billable = new DailyCostObservation(start.plusDays(14), new BigDecimal("25.00"), "USD");
        AnomalyEvaluation evalBillable = service.evaluateObservation(billable, observations, defaultConfig);
        assertEquals(DetectionStatus.EVALUATED, evalBillable.status());
        assertTrue(evalBillable.isAnomaly());
        assertEquals("HIGH", evalBillable.result().severity());
        assertNull(evalBillable.result().modifiedZScore(), "Modified Z-score must be null when MAD = 0");
        assertTrue(evalBillable.result().message().contains("zero-MAD tolerance fallback applied"));
    }

    @Test
    @DisplayName("13. Invalid currency code throws IllegalArgumentException")
    void testInvalidCurrencyCodeThrows() {
        List<DailyCostObservation> observations = List.of(
                createObs("2026-11-01", "10.00", "INVALID_CODE")
        );
        assertThrows(IllegalArgumentException.class,
                () -> service.analyze(observations, defaultConfig));
    }

    @Test
    @DisplayName("14. Null and empty inputs handled safely")
    void testNullAndEmptyInputs() {
        assertThrows(IllegalArgumentException.class, () -> service.analyze(null, defaultConfig));
        assertThrows(IllegalArgumentException.class, () -> service.analyze(List.of(), null));
        assertEquals(List.of(), service.analyze(List.of(), defaultConfig));

        List<DailyCostObservation> listWithNull = new ArrayList<>();
        listWithNull.add(createObs("2026-11-01", "10.00", "USD"));
        listWithNull.add(null);
        assertThrows(IllegalArgumentException.class, () -> service.analyze(listWithNull, defaultConfig));

        assertThrows(IllegalArgumentException.class,
                () -> service.evaluateObservation(null, List.of(), defaultConfig));
    }

    @Test
    @DisplayName("Standalone calculateMedian and calculateMad accuracy")
    void testMedianAndMadCalculations() {
        List<BigDecimal> values = List.of(
                new BigDecimal("10"), new BigDecimal("11"), new BigDecimal("10"),
                new BigDecimal("12"), new BigDecimal("11"), new BigDecimal("10"),
                new BigDecimal("11")
        );
        BigDecimal median = service.calculateMedian(values);
        assertEquals(0, new BigDecimal("11").compareTo(median));

        BigDecimal mad = service.calculateMad(values, median);
        assertEquals(0, new BigDecimal("1").compareTo(mad));

        List<BigDecimal> evenValues = List.of(new BigDecimal("10"), new BigDecimal("11"));
        BigDecimal evenMedian = service.calculateMedian(evenValues);
        assertEquals(0, new BigDecimal("10.5").compareTo(evenMedian));
    }

    @Test
    @DisplayName("15. Baseline window boundary: inclusion at day -14, exclusion at day -15 and target date")
    void testBaselineWindowBoundary() {
        // Target: Nov 15, 2026. With baselineWindowDays=14:
        //   windowStart = Nov 15 - 14 = Nov 1
        //   windowEnd   = Nov 15 - 1  = Nov 14
        //   Baseline window = [Nov 1, Nov 14] inclusive
        List<DailyCostObservation> observations = new ArrayList<>();

        // Oct 31 (15 days before target): MUST be excluded from baseline
        observations.add(createObs("2026-10-31", "100.00", "USD"));

        // Nov 1 through Nov 8: 4 × 10.00 and 4 × 12.00 alternating
        observations.add(createObs("2026-11-01", "10.00", "USD")); // exactly 14 days before — boundary
        observations.add(createObs("2026-11-02", "12.00", "USD"));
        observations.add(createObs("2026-11-03", "10.00", "USD"));
        observations.add(createObs("2026-11-04", "12.00", "USD"));
        observations.add(createObs("2026-11-05", "10.00", "USD"));
        observations.add(createObs("2026-11-06", "12.00", "USD"));
        observations.add(createObs("2026-11-07", "10.00", "USD"));
        observations.add(createObs("2026-11-08", "12.00", "USD"));

        // Target on Nov 15
        observations.add(createObs("2026-11-15", "50.00", "USD"));

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);

        // Sorted order: Oct31(0), Nov1(1)..Nov8(8), Nov15(9)
        AnomalyEvaluation eval = results.get(9);
        assertEquals(LocalDate.of(2026, 11, 15), eval.date());
        assertEquals(DetectionStatus.EVALUATED, eval.status());

        // Correct baseline = 8 observations from Nov 1-8: {10, 12, 10, 12, 10, 12, 10, 12}
        //   Sorted: 10, 10, 10, 10, 12, 12, 12, 12 → Median = (10+12)/2 = 11, MAD = 1
        //
        // If Oct 31 (100.00) were included → 9 obs, Median = 12 (5th value)
        // If target (50.00) leaked into baseline → different median
        // Median = 11 proves both exclusions hold.
        assertEquals(0, new BigDecimal("11").compareTo(eval.result().historicalMedian()),
                "Median = 11 proves Oct 31 is excluded and target is excluded from its own baseline");
        assertEquals(0, BigDecimal.ONE.compareTo(eval.result().mad()),
                "MAD = 1 confirms only Nov 1-8 observations were used");

        assertTrue(eval.isAnomaly(), "50.00 should be anomalous against median 11, MAD 1");
    }

    @Test
    @DisplayName("16. Current-day exclusion: target is not included in its own baseline")
    void testCurrentDayExclusion() {
        List<DailyCostObservation> observations = new ArrayList<>();

        // 7 linearly increasing historical observations (Nov 1-7)
        observations.add(createObs("2026-11-01", "10.00", "USD"));
        observations.add(createObs("2026-11-02", "11.00", "USD"));
        observations.add(createObs("2026-11-03", "12.00", "USD"));
        observations.add(createObs("2026-11-04", "13.00", "USD"));
        observations.add(createObs("2026-11-05", "14.00", "USD"));
        observations.add(createObs("2026-11-06", "15.00", "USD"));
        observations.add(createObs("2026-11-07", "16.00", "USD"));

        // Target on Nov 8: significantly higher amount
        observations.add(createObs("2026-11-08", "50.00", "USD"));

        List<AnomalyEvaluation> results = service.analyze(observations, defaultConfig);
        AnomalyEvaluation eval = results.get(7); // target at sorted index 7

        assertEquals(DetectionStatus.EVALUATED, eval.status());
        assertEquals(LocalDate.of(2026, 11, 8), eval.date());

        // Baseline = Nov 1-7: {10, 11, 12, 13, 14, 15, 16}
        // Median = 13 (4th of 7, the middle value)
        //
        // If target (50.00) leaked into baseline → {10, 11, 12, 13, 14, 15, 16, 50}
        //   Median = (13+14)/2 = 13.5
        //
        // Median = 13 proves the target was excluded.
        assertEquals(0, new BigDecimal("13").compareTo(eval.result().historicalMedian()),
                "Median = 13 proves the target's own value (50.00) is excluded from the baseline");

        // MAD = Median({|10-13|, |11-13|, |12-13|, |13-13|, |14-13|, |15-13|, |16-13|})
        //     = Median({3, 2, 1, 0, 1, 2, 3}) = Median({0, 1, 1, 2, 2, 3, 3}) = 2
        assertEquals(0, new BigDecimal("2").compareTo(eval.result().mad()));

        // M = 0.6745 × (50 - 13) / 2 = 0.6745 × 18.5 = 12.47825
        assertTrue(eval.isAnomaly());
        assertNotNull(eval.result().modifiedZScore());
        assertTrue(eval.result().modifiedZScore() > defaultConfig.modifiedZScoreThreshold());
        assertEquals("HIGH", eval.result().severity());
        assertTrue(eval.result().message().contains("significantly higher"));
    }

    @Test
    @DisplayName("17. LOW and MEDIUM severity boundary classification")
    void testSeverityBoundaryClassification() {
        // Baseline: 7 × 10.3255 and 7 × 11.6745
        //   Median = (10.3255 + 11.6745) / 2 = 11
        //   All |Xi - Median| = 0.6745, so MAD = 0.6745
        //   M = 0.6745 × diff / 0.6745 = diff
        //   This means the Modified Z-score equals the raw difference from the median,
        //   giving exact control over boundary values.
        //
        // Severity bands with default T = 3.5:
        //   NORMAL: |M| <= 3.5
        //   LOW:    3.5  < |M| <= 5.25   (1.5 × T)
        //   MEDIUM: 5.25 < |M| <= 10.5   (3.0 × T)
        //   HIGH:   |M| > 10.5
        LocalDate start = LocalDate.of(2026, 11, 1);
        List<DailyCostObservation> baseline = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            String amt = (i % 2 == 0) ? "10.3255" : "11.6745";
            baseline.add(new DailyCostObservation(start.plusDays(i), new BigDecimal(amt), "USD"));
        }

        // Verify baseline setup: median = 11, MAD = 0.6745
        AnomalyEvaluation verifyEval = service.evaluateObservation(
                createObs("2026-11-15", "11.00", "USD"), baseline, defaultConfig);
        assertEquals(0, new BigDecimal("11").compareTo(verifyEval.result().historicalMedian()),
                "Baseline median must be 11");
        assertEquals(0, new BigDecimal("0.6745").compareTo(verifyEval.result().mad()),
                "Baseline MAD must be 0.6745");
        assertFalse(verifyEval.isAnomaly(), "Exact median value should not be anomalous");

        // --- Case 1: M = 3.51 (just above T=3.5) → LOW ---
        // actual = 11 + 3.51 = 14.51
        AnomalyEvaluation eval1 = service.evaluateObservation(
                createObs("2026-11-15", "14.51", "USD"), baseline, defaultConfig);
        assertTrue(eval1.isAnomaly());
        assertEquals("LOW", eval1.result().severity(), "M=3.51 should be LOW (3.5 < 3.51 ≤ 5.25)");
        assertTrue(eval1.result().message().contains("higher"));

        // --- Case 2: M = 5.25 (exactly at 1.5×T boundary) → LOW (<=) ---
        // actual = 11 + 5.25 = 16.25
        AnomalyEvaluation eval2 = service.evaluateObservation(
                createObs("2026-11-15", "16.25", "USD"), baseline, defaultConfig);
        assertTrue(eval2.isAnomaly());
        assertEquals("LOW", eval2.result().severity(), "M=5.25 should be LOW (5.25 ≤ 5.25, boundary inclusive)");

        // --- Case 3: M = 5.26 (just above 1.5×T) → MEDIUM ---
        // actual = 11 + 5.26 = 16.26
        AnomalyEvaluation eval3 = service.evaluateObservation(
                createObs("2026-11-15", "16.26", "USD"), baseline, defaultConfig);
        assertTrue(eval3.isAnomaly());
        assertEquals("MEDIUM", eval3.result().severity(), "M=5.26 should be MEDIUM (5.26 > 5.25)");

        // --- Case 4: M = 10.5 (exactly at 3×T boundary) → MEDIUM (<=) ---
        // actual = 11 + 10.5 = 21.50
        AnomalyEvaluation eval4 = service.evaluateObservation(
                createObs("2026-11-15", "21.50", "USD"), baseline, defaultConfig);
        assertTrue(eval4.isAnomaly());
        assertEquals("MEDIUM", eval4.result().severity(), "M=10.5 should be MEDIUM (10.5 ≤ 10.5, boundary inclusive)");

        // --- Case 5: M = 10.51 (just above 3×T) → HIGH ---
        // actual = 11 + 10.51 = 21.51
        AnomalyEvaluation eval5 = service.evaluateObservation(
                createObs("2026-11-15", "21.51", "USD"), baseline, defaultConfig);
        assertTrue(eval5.isAnomaly());
        assertEquals("HIGH", eval5.result().severity(), "M=10.51 should be HIGH (10.51 > 10.5)");
        assertTrue(eval5.result().message().contains("higher"));

        // --- Case 6: Negative deviation M = -3.51 → LOW ---
        // actual = 11 - 3.51 = 7.49
        AnomalyEvaluation eval6 = service.evaluateObservation(
                createObs("2026-11-15", "7.49", "USD"), baseline, defaultConfig);
        assertTrue(eval6.isAnomaly());
        assertEquals("LOW", eval6.result().severity(), "M=-3.51, |M|=3.51 → LOW");
        assertTrue(eval6.result().message().contains("lower"));

        // --- Case 7: Negative deviation M = -10.51 → HIGH ---
        // actual = 11 - 10.51 = 0.49
        AnomalyEvaluation eval7 = service.evaluateObservation(
                createObs("2026-11-15", "0.49", "USD"), baseline, defaultConfig);
        assertTrue(eval7.isAnomaly());
        assertEquals("HIGH", eval7.result().severity(), "M=-10.51, |M|=10.51 → HIGH");
        assertTrue(eval7.result().message().contains("lower"));
    }
}
