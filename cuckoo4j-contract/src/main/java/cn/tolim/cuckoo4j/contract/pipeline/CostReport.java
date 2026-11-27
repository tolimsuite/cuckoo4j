package cn.tolim.cuckoo4j.contract.pipeline;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Aggregated cost ledger, grouped by currency.
 */
public record CostReport(Map<String, CurrencyTotal> totals, int entries) {

    public CostReport {
        Objects.requireNonNull(totals, "totals");
        totals = Collections.unmodifiableMap(new LinkedHashMap<>(totals));
        if (entries < 0) {
            throw new IllegalArgumentException("entries must not be negative");
        }
    }

    public static CostReport empty() {
        return new CostReport(Map.of(), 0);
    }

    public static CostReport of(List<CostEntry> entries) {
        Map<String, BigDecimal> baselines = new LinkedHashMap<>();
        Map<String, BigDecimal> actuals = new LinkedHashMap<>();
        for (CostEntry entry : entries) {
            String currency = entry.estimate().currency();
            baselines.merge(currency, entry.estimate().baseline(), BigDecimal::add);
            actuals.merge(currency, entry.estimate().actual(), BigDecimal::add);
        }
        Map<String, CurrencyTotal> totals = new LinkedHashMap<>();
        for (String currency : baselines.keySet()) {
            totals.put(currency, new CurrencyTotal(currency, baselines.get(currency), actuals.get(currency)));
        }
        return new CostReport(totals, entries.size());
    }

    public CurrencyTotal total(String currency) {
        return totals.getOrDefault(currency, new CurrencyTotal(currency, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    /**
     * Totals for one currency.
     */
    public record CurrencyTotal(String currency, BigDecimal baseline, BigDecimal actual) {

        public CurrencyTotal {
            Objects.requireNonNull(currency, "currency");
            Objects.requireNonNull(baseline, "baseline");
            Objects.requireNonNull(actual, "actual");
            baseline = baseline.setScale(6, RoundingMode.HALF_UP);
            actual = actual.setScale(6, RoundingMode.HALF_UP);
        }

        public BigDecimal savings() {
            return baseline.subtract(actual);
        }

        public BigDecimal savingsRatio() {
            if (baseline.signum() == 0) {
                return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
            }
            return savings().divide(baseline, 4, RoundingMode.HALF_UP);
        }
    }
}