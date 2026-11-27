package simulations;

import static io.gatling.javaapi.core.CoreDsl.constantUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.details;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * Steady load at a fixed arrival rate, with the thresholds that make the run
 * pass or fail. A failed assertion makes Gatling exit non-zero, and
 * {@code gatlingRun} fails the Gradle build with it.
 * <p>
 * The assertions target the named requests, not {@code global()}, so the
 * warm-up seconds at the start are not part of the verdict. There is no
 * throughput assertion: in an open model the arrival rate is fixed, and a
 * service that cannot keep up shows it as a growing queue - which the latency
 * percentiles already catch.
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
                .exec(mixed())
                .injectOpen(constantUsersPerSec(rate).during(warmupSeconds() + duration)))
                .protocols(httpProtocol)
                .assertions(
                        details("history").responseTime().percentile(95.0).lt(intProperty("load.p95Ms", 50)),
                        details("history").responseTime().percentile(99.0).lt(intProperty("load.p99Ms", 150)),
                        details("place order").responseTime().percentile(95.0)
                                .lt(intProperty("load.writeP95Ms", 100)),
                        global().failedRequests().percent().lt(1.0));
    }
}
