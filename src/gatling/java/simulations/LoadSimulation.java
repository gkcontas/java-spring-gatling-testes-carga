package simulations;

import static io.gatling.javaapi.core.CoreDsl.constantUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * Steady load at a fixed arrival rate, with the thresholds that make the run
 * pass or fail. A failed assertion makes Gatling exit non-zero, and
 * {@code gatlingRun} fails the Gradle build with it.
 * <p>
 * The thresholds are absolute and belong to this machine: they say "this
 * service, on this hardware, at this rate". The comparison against a stored
 * baseline ({@code gatlingCompare}) is what travels between machines.
 */
public class LoadSimulation extends OrdersSimulation {

    {
        int rate = intProperty("load.rate", 100);
        int duration = intProperty("load.duration", 60);

        setUp(scenario("steady load")
                .exec(mixed(""))
                .injectOpen(constantUsersPerSec(rate).during(duration)))
                .protocols(httpProtocol)
                .assertions(
                        global().responseTime().percentile(95.0).lt(intProperty("load.p95Ms", 50)),
                        global().responseTime().percentile(99.0).lt(intProperty("load.p99Ms", 150)),
                        global().failedRequests().percent().lt(1.0),
                        // an open model that cannot keep up still "sends" the
                        // rate; what proves capacity is what came back
                        global().requestsPerSec().gte(rate * 0.95));
    }
}
