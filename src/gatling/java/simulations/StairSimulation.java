package simulations;

import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.feed;
import static io.gatling.javaapi.core.CoreDsl.incrementUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * Ramp in steps to find the knee: the rate at which latency stops being flat.
 * <p>
 * A continuous ramp gives one set of percentiles for the whole run, which mixes
 * the comfortable minute with the saturated one. Here every request is named
 * after the step it was sent in ("history @ 0150 rps"), so the report has one
 * row per step and the knee is read straight from the table.
 * <p>
 * No assertions: this is exploration, it is expected to break the service.
 */
public class StairSimulation extends OrdersSimulation {

    {
        int start = intProperty("load.stairStart", 50);
        int step = intProperty("load.stairStep", 50);
        int steps = intProperty("load.stairSteps", 8);
        int levelSeconds = intProperty("load.stairSeconds", 20);

        setUp(scenario("stair")
                .exec(session -> {
                    int level = Math.min(steps - 1, (int) (elapsedSeconds() / levelSeconds));
                    return session.set("level", String.format("%04d", start + level * step));
                })
                .exec(feed(requests()))
                .exec(history("history @ #{level} rps"))
                .injectOpen(incrementUsersPerSec(step)
                        .times(steps)
                        .eachLevelLasting(levelSeconds)
                        .startingFrom(start)))
                .protocols(httpProtocol);
    }
}
