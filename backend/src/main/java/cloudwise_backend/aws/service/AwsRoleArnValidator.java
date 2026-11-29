package cloudwise_backend.aws.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Authoritative validator and parser for customer AWS IAM Role ARNs.
 */
public final class AwsRoleArnValidator {

    private static final Pattern IAM_ROLE_ARN_PATTERN = Pattern.compile(
            "^arn:aws:iam::(\\d{12}):role/(?:[A-Za-z0-9+=,.@_-]+/)*[A-Za-z0-9+=,.@_-]{1,64}$"
    );

    private AwsRoleArnValidator() {
    }

    /**
     * Validates a customer IAM Role ARN and extracts the 12-digit AWS account ID.
     *
     * @param roleArn raw role ARN supplied by the user or persisted on a connection
     * @return extracted 12-digit AWS account ID
     * @throws IllegalArgumentException if the ARN is blank, malformed, wildcarded, a user ARN, or uses an unsupported partition
     */
    public static String validateAndExtractAccountId(String roleArn) {
        if (roleArn == null || roleArn.isBlank()) {
            throw new IllegalArgumentException("IAM Role ARN is required");
        }

        String trimmed = roleArn.trim();
        Matcher matcher = IAM_ROLE_ARN_PATTERN.matcher(trimmed);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                    "Invalid AWS IAM Role ARN. Expected format: arn:aws:iam::<12-digit-account-id>:role/<role-name>"
            );
        }

        return matcher.group(1);
    }

    public static String normalize(String roleArn) {
        validateAndExtractAccountId(roleArn);
        return roleArn.trim();
    }
}
