package reports;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class RunComparisonTest {

    private static RunSummary.RequestStats stats(String name, long p95, long ko) {
        return new RunSummary.RequestStats(name, 1000, 1000 - ko, ko, 100.0, 1, p95 / 2, p95 / 2, p95, p95 * 2,
                p95 * 3, p95 / 2);
    }

    private static RunSummary run(RunSummary.RequestStats... requests) {
        return new RunSummary("loadsimulation", "loadsimulation-1", List.of(requests));
    }

    @Test
    void p95AboveToleranceIsARegression() {
        RunComparison comparison = RunComparison.compare(
                run(stats("history", 100, 0)), run(stats("history", 125, 0)), 20, 5);

        assertThat(comparison.regressed()).isTrue();
        assertThat(comparison.table()).contains("p95 +25%  REGRESSION");
    }

    @Test
    void withinToleranceOrFasterPasses() {
        assertThat(RunComparison.compare(run(stats("history", 100, 0)), run(stats("history", 119, 0)), 20, 5)
                .regressed()).isFalse();
        assertThat(RunComparison.compare(run(stats("history", 100, 0)), run(stats("history", 10, 0)), 20, 5)
                .regressed()).isFalse();
    }

    @Test
    void smallAbsoluteDeltaIsNoiseEvenIfThePercentageIsHigh() {
        RunComparison comparison = RunComparison.compare(
                run(stats("history", 2, 0)), run(stats("history", 4, 0)), 20, 5);

        assertThat(comparison.regressed()).isFalse();
        assertThat(comparison.table()).contains("p95 +100%");
    }

    @Test
    void moreErrorsIsARegressionEvenWhenFaster() {
        RunComparison comparison = RunComparison.compare(
                run(stats("history", 100, 0)), run(stats("history", 50, 3)), 20, 5);

        assertThat(comparison.regressed()).isTrue();
        assertThat(comparison.table()).contains("errors 0 -> 3");
    }

    @Test
    void newAndMissingRequestsAreReportedButDoNotFail() {
        RunComparison comparison = RunComparison.compare(
                run(stats("history", 100, 0)), run(stats("place order", 100, 0)), 20, 5);

        assertThat(comparison.regressed()).isFalse();
        assertThat(comparison.rows()).extracting(RunComparison.Row::name)
                .containsExactly("place order", "history");
        assertThat(comparison.table()).contains("new").contains("missing");
    }

    @Test
    void warmUpAndTheTotalRowAreShownButNotGated() {
        RunComparison comparison = RunComparison.compare(
                run(stats("All Requests", 10, 0), stats("warm-up history", 10, 0), stats("history 0 warm-up", 10, 0),
                        stats("history", 9, 0)),
                run(stats("All Requests", 200, 0), stats("warm-up history", 300, 0), stats("history 0 warm-up", 300, 0),
                        stats("history", 9, 0)),
                20, 5);

        assertThat(comparison.regressed()).isFalse();
        assertThat(comparison.table()).contains("(not gated)");
    }
}
