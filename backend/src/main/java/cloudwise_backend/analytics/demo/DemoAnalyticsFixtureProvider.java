package cloudwise_backend.analytics.demo;

import cloudwise_backend.analytics.anomaly.DailyCostObservation;
import cloudwise_backend.aws.entity.AwsCostRecord;
import cloudwise_backend.aws.entity.AwsMetricRecord;
import cloudwise_backend.aws.entity.AwsResource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic in-memory synthetic AWS dataset provider for Demo Mode.
 * <p>
 * Never writes to PostgreSQL and never calls AWS APIs.
 * Uses a fixed reference end date so all outputs and tests are 100% reproducible.
 */
public class DemoAnalyticsFixtureProvider {

    public static final LocalDate DEFAULT_END_DATE = LocalDate.of(2026, 11, 25);
    public static final String DEMO_ACCOUNT_ID = "DEMO-000000000000";
    public static final String DEMO_CURRENCY = "USD";

    private final LocalDate endDate;

    public DemoAnalyticsFixtureProvider() {
        this(DEFAULT_END_DATE);
    }

    public DemoAnalyticsFixtureProvider(LocalDate endDate) {
        if (endDate == null) {
            throw new IllegalArgumentException("End date cannot be null");
        }
        this.endDate = endDate;
    }

    /**
     * Generates 21 days of deterministic daily cost observations partitioned by service.
     * Includes:
     * - AmazonEC2: normal baseline (~42-46 USD) with a significant spike (185.00 USD) on day 21
     * - AmazonS3: stable daily cost (~6.20-6.50 USD)
     * - AmazonRDS: moderate weekly variation (18.00-24.00 USD)
     * - AWSLambda: low variable cost with a documented negative credit adjustment (-0.80 USD)
     */
    public Map<String, List<DailyCostObservation>> getCostObservationsByService() {
        LocalDate startDate = endDate.minusDays(20); // 21 days inclusive

        String[] ec2Amounts = {
                "42.50", "43.10", "44.00", "42.80", "45.20", "43.60", "42.90",
                "43.40", "44.10", "42.70", "45.00", "43.90", "44.30", "42.60",
                "43.80", "44.50", "42.90", "45.10", "43.70", "44.20", "185.00"
        };

        String[] s3Amounts = {
                "6.25", "6.30", "6.28", "6.35", "6.40", "6.22", "6.20",
                "6.26", "6.31", "6.29", "6.36", "6.42", "6.24", "6.21",
                "6.27", "6.32", "6.30", "6.37", "6.41", "6.23", "6.22"
        };

        String[] rdsAmounts = {
                "21.00", "22.50", "23.80", "22.10", "20.40", "18.50", "18.20",
                "21.30", "22.80", "24.00", "22.40", "20.70", "18.80", "18.40",
                "21.60", "23.00", "24.20", "22.60", "20.90", "19.00", "18.60"
        };

        // Day 12 (-0.80 USD) represents a synthetic AWS Free Tier / billing credit adjustment
        String[] lambdaAmounts = {
                "0.65", "0.72", "0.80", "0.58", "0.95", "0.45", "0.48",
                "0.70", "0.75", "0.82", "0.60", "-0.80", "0.50", "0.52",
                "0.68", "0.74", "0.85", "0.62", "0.90", "0.49", "0.51"
        };

        Map<String, List<DailyCostObservation>> map = new LinkedHashMap<>();
        map.put("AmazonEC2", toObservations(startDate, ec2Amounts));
        map.put("AmazonS3", toObservations(startDate, s3Amounts));
        map.put("AmazonRDS", toObservations(startDate, rdsAmounts));
        map.put("AWSLambda", toObservations(startDate, lambdaAmounts));
        return map;
    }

    public List<AwsCostRecord> getCostRecords() {
        List<AwsCostRecord> records = new ArrayList<>();
        for (Map.Entry<String, List<DailyCostObservation>> entry : getCostObservationsByService().entrySet()) {
            String service = entry.getKey();
            for (DailyCostObservation obs : entry.getValue()) {
                AwsCostRecord rec = new AwsCostRecord();
                rec.setCostDate(obs.date());
                rec.setService(service);
                rec.setAmount(obs.amount());
                rec.setCurrency(obs.currency());
                rec.setRegion("DEMO-GLOBAL");
                records.add(rec);
            }
        }
        return List.copyOf(records);
    }

    public List<AwsResource> getResources() {
        AwsResource runningEc2 = new AwsResource();
        runningEc2.setResourceId("i-demo-ec2-001");
        runningEc2.setResourceType("EC2");
        runningEc2.setResourceName("demo-app-worker");
        runningEc2.setState("running");
        runningEc2.setRegion("ap-south-1");
        runningEc2.setAvailabilityZone("ap-south-1a");

        AwsResource stoppedEc2 = new AwsResource();
        stoppedEc2.setResourceId("i-demo-ec2-002");
        stoppedEc2.setResourceType("EC2");
        stoppedEc2.setResourceName("demo-batch-standby");
        stoppedEc2.setState("stopped");
        stoppedEc2.setRegion("ap-south-1");
        stoppedEc2.setAvailabilityZone("ap-south-1b");

        AwsResource unattachedEbs = new AwsResource();
        unattachedEbs.setResourceId("vol-demo-ebs-001");
        unattachedEbs.setResourceType("EBS");
        unattachedEbs.setResourceName("demo-orphan-volume");
        unattachedEbs.setState("available");
        unattachedEbs.setRegion("ap-south-1");
        unattachedEbs.setAvailabilityZone("ap-south-1a");

        AwsResource attachedEbs = new AwsResource();
        attachedEbs.setResourceId("vol-demo-ebs-002");
        attachedEbs.setResourceType("EBS");
        attachedEbs.setResourceName("demo-active-root");
        attachedEbs.setState("in-use");
        attachedEbs.setRegion("ap-south-1");
        attachedEbs.setAvailabilityZone("ap-south-1a");

        return List.of(runningEc2, stoppedEc2, unattachedEbs, attachedEbs);
    }

    /**
     * Generates 14 days of deterministic CPUUtilization AVERAGE datapoints (1 per day, 312h span)
     * for the running demo EC2 instance i-demo-ec2-001.
     */
    public List<AwsMetricRecord> getCpuMetrics() {
        Instant startInstant = endDate.minusDays(13).atStartOfDay(ZoneOffset.UTC).toInstant();
        double[] cpuValues = {
                2.1, 2.4, 1.9, 2.8, 3.1, 1.7, 2.0,
                2.3, 2.5, 2.2, 2.9, 2.6, 1.8, 2.4
        };

        List<AwsMetricRecord> metrics = new ArrayList<>(cpuValues.length);
        for (int i = 0; i < cpuValues.length; i++) {
            AwsMetricRecord m = new AwsMetricRecord();
            m.setResourceId("i-demo-ec2-001");
            m.setMetricName("CPUUtilization");
            m.setStatistic("AVERAGE");
            m.setValue(cpuValues[i]);
            m.setUnit("Percent");
            m.setTimestamp(startInstant.plus(i * 24L, ChronoUnit.HOURS));
            m.setRegion("ap-south-1");
            metrics.add(m);
        }
        return List.copyOf(metrics);
    }

    private static List<DailyCostObservation> toObservations(LocalDate startDate, String[] amounts) {
        List<DailyCostObservation> list = new ArrayList<>(amounts.length);
        for (int i = 0; i < amounts.length; i++) {
            list.add(new DailyCostObservation(
                    startDate.plusDays(i),
                    new BigDecimal(amounts[i]),
                    DEMO_CURRENCY
            ));
        }
        return List.copyOf(list);
    }
}
