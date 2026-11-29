package cloudwise_backend.aws.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AwsRoleArnValidatorTest {

    @Test
    void acceptsCloudWiseCustomerRoleArn() {
        String accountId = AwsRoleArnValidator.validateAndExtractAccountId(
                "arn:aws:iam::123456789012:role/CloudWiseCustomerRole"
        );
        assertEquals("123456789012", accountId);
    }

    @Test
    void acceptsCloudWiseReadOnlyRoleArn() {
        String accountId = AwsRoleArnValidator.validateAndExtractAccountId(
                "arn:aws:iam::748076390893:role/CloudWiseReadOnlyRole"
        );
        assertEquals("748076390893", accountId);
    }

    @Test
    void acceptsValidIamRolePath() {
        String accountId = AwsRoleArnValidator.validateAndExtractAccountId(
                "arn:aws:iam::123456789012:role/service-role/team/CloudWiseReadOnlyRole"
        );
        assertEquals("123456789012", accountId);
    }

    @Test
    void rejectsMalformedWildcardUserAndUnsupportedPartitionArns() {
        assertThrows(IllegalArgumentException.class,
                () -> AwsRoleArnValidator.validateAndExtractAccountId(""));
        assertThrows(IllegalArgumentException.class,
                () -> AwsRoleArnValidator.validateAndExtractAccountId("not-an-arn"));
        assertThrows(IllegalArgumentException.class,
                () -> AwsRoleArnValidator.validateAndExtractAccountId("arn:aws:iam::123456789012:role/*"));
        assertThrows(IllegalArgumentException.class,
                () -> AwsRoleArnValidator.validateAndExtractAccountId("arn:aws:iam::123456789012:role/team/*"));
        assertThrows(IllegalArgumentException.class,
                () -> AwsRoleArnValidator.validateAndExtractAccountId("arn:aws:iam::123456789012:user/cloudwise-local-dev"));
        assertThrows(IllegalArgumentException.class,
                () -> AwsRoleArnValidator.validateAndExtractAccountId("arn:aws-cn:iam::123456789012:role/CloudWiseReadOnlyRole"));
        assertThrows(IllegalArgumentException.class,
                () -> AwsRoleArnValidator.validateAndExtractAccountId("arn:aws:iam::12345:role/CloudWiseReadOnlyRole"));
    }
}
