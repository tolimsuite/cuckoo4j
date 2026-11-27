package cn.tolim.cuckoo4j.contract.intent;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * Optional cost ceiling for a single request.
 */
public record CostBudget(Optional<BigDecimal> maxAmount, String currency) {

    public CostBudget {
        Objects.requireNonNull(maxAmount, "maxAmount");
        Objects.requireNonNull(currency, "currency");
        if (currency.isBlank()) {
            throw new IllegalArgumentException("currency must not be blank");
        }
        maxAmount.ifPresent(amount -> {
            if (amount.signum() < 0) {
                throw new IllegalArgumentException("Cost budget must not be negative");
            }
        });
    }

    public static CostBudget unlimited() {
        return new CostBudget(Optional.empty(), "USD");
    }

    public static CostBudget of(BigDecimal maxAmount, String currency) {
        return new CostBudget(Optional.of(maxAmount), currency);
    }

    public static CostBudget of(String maxAmount, String currency) {
        return of(new BigDecimal(maxAmount), currency);
    }

    public boolean isUnlimited() {
        return maxAmount.isEmpty();
    }

    public boolean allows(BigDecimal amount) {
        return maxAmount.isEmpty() || amount.compareTo(maxAmount.get()) <= 0;
    }
}