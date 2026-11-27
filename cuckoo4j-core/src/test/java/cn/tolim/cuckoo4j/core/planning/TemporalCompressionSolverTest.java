package cn.tolim.cuckoo4j.core.planning;

import cn.tolim.cuckoo4j.contract.capability.DurationRange;
import cn.tolim.cuckoo4j.contract.error.PlanningException;
import cn.tolim.cuckoo4j.contract.intent.CompressionPolicy;
import cn.tolim.cuckoo4j.contract.plan.Degradation;
import cn.tolim.cuckoo4j.contract.plan.PostProcessOperation;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporalCompressionSolverTest {

    private final TemporalCompressionSolver solver = new TemporalCompressionSolver();
    private final DurationRange range = DurationRange.ofSeconds(4, 15);

    @Test
    void exactDurationStaysSingleAndUntouched() {
        TemporalCompressionSolver.TemporalPlan plan =
                solver.solve(Duration.ofSeconds(10), range, CompressionPolicy.balanced());

        assertEquals(1, plan.segments().size());
        assertEquals(Duration.ofSeconds(10), plan.segments().getFirst().generatedDuration());
        assertEquals(1.0, plan.segments().getFirst().stretchFactor());
        assertTrue(plan.postProcessing().isEmpty());
        assertTrue(plan.degradations().isEmpty());
    }

    @Test
    void thirtySecondsBecomesFifteenGeneratedAndTwoTimesStretch() {
        TemporalCompressionSolver.TemporalPlan plan =
                solver.solve(Duration.ofSeconds(30), range, CompressionPolicy.balanced());

        assertEquals(1, plan.segments().size());
        TemporalCompressionSolver.SegmentTiming segment = plan.segments().getFirst();
        assertEquals(Duration.ofSeconds(15), segment.generatedDuration());
        assertEquals(Duration.ofSeconds(30), segment.outputDuration());
        assertEquals(2.0, segment.stretchFactor(), 1e-9);
        assertEquals(2.0, plan.overallStretchFactor(), 1e-9);
        assertTrue(plan.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.DURATION_STRETCHED));
        assertTrue(plan.postProcessing().stream()
                .anyMatch(operation -> operation instanceof PostProcessOperation.Trim));
    }

    @Test
    void fortySecondsSplitsWhenSingleStretchWouldExceedTheCap() {
        TemporalCompressionSolver.TemporalPlan plan =
                solver.solve(Duration.ofSeconds(40), range, CompressionPolicy.balanced());

        assertEquals(2, plan.segments().size());
        assertEquals(Duration.ofSeconds(40), plan.targetDuration());
        assertTrue(plan.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.DURATION_SPLIT));
        for (TemporalCompressionSolver.SegmentTiming segment : plan.segments()) {
            assertTrue(segment.generatedDuration().compareTo(Duration.ofSeconds(4)) >= 0);
            assertTrue(segment.generatedDuration().compareTo(Duration.ofSeconds(15)) <= 0);
            assertTrue(segment.stretchFactor() <= 2.0 + 1e-9);
        }
        Duration output = plan.segments().stream()
                .map(TemporalCompressionSolver.SegmentTiming::outputDuration)
                .reduce(Duration.ZERO, Duration::plus);
        assertEquals(Duration.ofSeconds(40), output);
    }

    @Test
    void shorterThanMinimumIsPaddedAndTrimmed() {
        TemporalCompressionSolver.TemporalPlan plan =
                solver.solve(Duration.ofSeconds(2), range, CompressionPolicy.balanced());

        assertEquals(1, plan.segments().size());
        assertEquals(Duration.ofSeconds(4), plan.segments().getFirst().generatedDuration());
        assertEquals(1.0, plan.segments().getFirst().stretchFactor());
        assertTrue(plan.degradations().stream()
                .anyMatch(degradation -> degradation.type() == Degradation.Type.DURATION_TRIMMED));
    }

    @Test
    void fractionalDurationPrefersSmallStretchOverExtraSecond() {
        TemporalCompressionSolver.TemporalPlan plan =
                solver.solve(Duration.ofMillis(5_500), range, CompressionPolicy.balanced());

        assertEquals(Duration.ofSeconds(5), plan.segments().getFirst().generatedDuration());
        assertEquals(1.1, plan.segments().getFirst().stretchFactor(), 1e-9);
    }

    @Test
    void exactPolicyRejectsUnrepresentableLongRequest() {
        assertThrows(PlanningException.class,
                () -> solver.solve(Duration.ofSeconds(30), range, CompressionPolicy.exactOnly()));
    }

    @Test
    void segmentCapIsEnforced() {
        CompressionPolicy policy = CompressionPolicy.balanced().withMaxSegments(1);
        assertThrows(PlanningException.class,
                () -> solver.solve(Duration.ofSeconds(40), range, policy));
    }

    @Test
    void hundredSecondsUsesFourSegmentsWithinPolicy() {
        TemporalCompressionSolver.TemporalPlan plan =
                solver.solve(Duration.ofSeconds(100), range, CompressionPolicy.balanced());

        assertEquals(4, plan.segments().size());
        Duration generated = plan.totalGeneratedDuration();
        assertTrue(generated.toSeconds() >= 45 && generated.toSeconds() <= 60);
        assertEquals(100.0 / generated.toMillis() * 1000.0,
                plan.overallStretchFactor(), 1e-6);
    }
}