package cn.tolim.cuckoo4j.contract.plan;

import cn.tolim.cuckoo4j.contract.capability.CostUnit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * Estimated provider cost before and after compression.
 *
 * <p>{@code baseline} is the cost of satisfying the request without the compression plan;
 * {@code actual} is the cost of the plan that will actually run. All amounts use the same
 * currency.</p>
 */
public record CostEstimate(
        String currency,
        BigDecimal baseline,
        BigDecimal actual,
        List<CostLine> lines) {

    private static final int SCALE = 6;

    public CostEstimate {
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(baseline, "baseline");
        Objects.requireNonNull(actual, "actual");
        if (currency.isBlank()) {
            throw new IllegalArgumentException("currency must not be blank");
        }
        if (baseline.signum() < 0 || actual.signum() < 0) {
            throw new IllegalArgumentException("Cost estimates must not be negative");
        }
        lines = lines == null ? List.of() : List.copyOf(lines);
        baseline = baseline.setScale(SCALE, RoundingMode.HALF_UP);
        actual = actual.setScale(SCALE, RoundingMode.HALF_UP);
    }

    public static CostEstimate zero(String currency) {
        return new CostEstimate(currency, BigDecimal.ZERO, BigDecimal.ZERO, List.of());
    }

    public BigDecimal savings() {
        return baseline.subtract(actual);
    }

    /**
     * @return saved fraction of the baseline, between -1 and 1; zero when the baseline is zero
     */
    public BigDecimal savingsRatio() {
        if (baseline.signum() == 0) {
            return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }
        return savings().divide(baseline, 4, RoundingMode.HALF_UP);
    }

    public boolean under(CostEstimate other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Cannot compare estimates in different currencies");
        }
        return actual.compareTo(other.actual) < 0;
    }

    /**
     * One priced planning line.
     */
    public record CostLine(
            String label,
            CostUnit unit,
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal amount) {

        public CostLine {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(unit, "unit");
            Objects.requireNonNull(quantity, "quantity");
            Objects.requireNonNull(unitPrice, "unitPrice");
            Objects.requireNonNull(amount, "amount");
            if (quantity.signum() < 0 || unitPrice.signum() < 0 || amount.signum() < 0) {
                throw new IllegalArgumentException("Cost line values must not be negative");
            }
        }
    }
}