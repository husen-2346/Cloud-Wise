
package cloudwise_backend.analytics.anomaly;

import java.math.BigDecimal;
import java.util.Currency;

public final class CurrencyTolerance {

    private CurrencyTolerance() {
    }

    public static BigDecimal getAbsoluteTolerance(String currencyCode) {
        Currency currency = Currency.getInstance(currencyCode);

        int fractionDigits = currency.getDefaultFractionDigits();

        if (fractionDigits < 0) {
            throw new IllegalArgumentException(
                    "Unsupported currency precision: " + currencyCode
            );
        }

        return BigDecimal.ONE.movePointLeft(fractionDigits);
    }
}
