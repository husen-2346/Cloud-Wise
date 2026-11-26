package cloudwise_backend.analytics.optimization;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * Evidence-based cloud cost optimization recommendation.
 */
public record OptimizationRecommendation(
        String resourceId,
        String service,
        RecommendationCategory category,
        String title,
        String description,
        String reason,
        String evidence,
        RecommendationConfidence confidence,
        RecommendationPriority priority,
        BigDecimal estimatedSavings,
        String currency,
        String suggestedAction
) {
    public OptimizationRecommendation {
        if (service == null || service.isBlank()) {
            throw new IllegalArgumentException("Service cannot be blank");
        }
        if (category == null) {
            throw new IllegalArgumentException("Category cannot be null");
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Title cannot be blank");
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Description cannot be blank");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Reason cannot be blank");
        }
        if (evidence == null || evidence.isBlank()) {
            throw new IllegalArgumentException("Evidence cannot be blank");
        }
        if (confidence == null) {
            throw new IllegalArgumentException("Confidence cannot be null");
        }
        if (priority == null) {
            throw new IllegalArgumentException("Priority cannot be null");
        }
        if (suggestedAction == null || suggestedAction.isBlank()) {
            throw new IllegalArgumentException("Suggested action cannot be blank");
        }

        if (estimatedSavings != null) {
            if (estimatedSavings.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Estimated savings cannot be negative");
            }
            if (currency == null || currency.isBlank()) {
                throw new IllegalArgumentException("Currency is required when estimated savings is present");
            }
            Currency.getInstance(currency);
        } else if (currency != null && !currency.isBlank()) {
            Currency.getInstance(currency);
        }
    }
}
