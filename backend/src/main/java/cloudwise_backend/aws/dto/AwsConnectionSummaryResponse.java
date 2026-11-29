package cloudwise_backend.aws.dto;

import java.time.LocalDateTime;

/**
 * Safe summary of a persisted AWS connection for the authenticated user.
 * Never exposes External IDs or temporary credentials.
 */
public record AwsConnectionSummaryResponse(
        Long connectionId,
        String accountId,
        String roleArn,
        String status,
        LocalDateTime createdAt
) {}
