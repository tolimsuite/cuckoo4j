package cn.tolim.cuckoo4j.contract.capability;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Declarative per-unit pricing for one model. A missing unit costs zero.
 *
 * <p>Prices are planning inputs, not a substitute for a provider invoice. Providers may override
 * the actual amount in their usage metadata.</p>
 */
public record CostProfile(String currency, Map<CostUnit, BigDecimal> rates) {

    public CostProfile {
        Objects.requireNonNull(currency, "currency");
        if (currency.isBlank()) {
            throw new IllegalArgumentException("currency must not be blank");
        }
        Objects.requireNonNull(rates, "rates");
        EnumMap<CostUnit, BigDecimal> copy = new EnumMap<>(CostUnit.class);
        for (Map.Entry<CostUnit, BigDecimal> entry : rates.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "rate unit");
            BigDecimal value = Objects.requireNonNull(entry.getValue(), "rate value");
            if (value.signum() < 0) {
                throw new IllegalArgumentException("Cost rates must not be negative: " + entry.getKey());
            }
            copy.put(entry.getKey(), value);
        }
        rates = Collections.unmodifiableMap(copy);
    }

    public static CostProfile free(String currency) {
        return new CostProfile(currency, Map.of());
    }

    public static CostProfile of(String currency, Map<CostUnit, BigDecimal> rates) {
        return new CostProfile(currency, rates);
    }

    /**
     * @param unit billing unit
     * @return the configured rate, or zero when the model does not bill that unit
     */
    public BigDecimal rate(CostUnit unit) {
        Objects.requireNonNull(unit, "unit");
        return rates.getOrDefault(unit, BigDecimal.ZERO);
    }

    public boolean hasRate(CostUnit unit) {
        return rates.containsKey(unit);
    }
}