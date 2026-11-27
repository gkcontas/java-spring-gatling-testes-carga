package reports;

import java.util.List;

/**
 * The numbers of one Gatling run, in a format this project owns.
 * <p>
 * The open-source Gatling report no longer ships a machine-readable stats
 * file: the numbers only exist inside index.html and a binary simulation.log.
 * Baselines are kept in this format instead, so a change in Gatling's HTML
 * breaks the extractor once - not every stored baseline.
 */
public record RunSummary(String simulation, String run, List<RequestStats> requests) {

    public record RequestStats(
            String name,
            long total,
            long ok,
            long ko,
            double rps,
            long min,
            long p50,
            long p75,
            long p95,
            long p99,
            long max,
            long mean) {
    }

    public RequestStats request(String name) {
        return requests.stream().filter(r -> r.name().equals(name)).findFirst().orElse(null);
    }
}
