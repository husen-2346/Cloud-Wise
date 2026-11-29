package cloudwise_backend.aws.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.costexplorer.CostExplorerClient;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.sts.StsClient;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class AwsConfigTest {

    @Test
    void createsAllAwsClientBeansWithoutLocalAwsProfile() {
        AwsConfig config = new AwsConfig();
        ReflectionTestUtils.setField(config, "awsRegion", "ap-south-1");
        ReflectionTestUtils.setField(config, "platformAwsProfile", "cloudwise-dev");

        try (StsClient stsClient = config.stsClient();
             StsClient platformStsClient = config.platformStsClient();
             Ec2Client ec2Client = config.ec2Client();
             CloudWatchClient cloudWatchClient = config.cloudWatchClient();
             CostExplorerClient costExplorerClient = config.costExplorerClient()) {
            assertNotNull(stsClient);
            assertNotNull(platformStsClient);
            assertNotNull(ec2Client);
            assertNotNull(cloudWatchClient);
            assertNotNull(costExplorerClient);
        }
    }
}
