package simulations;

import static io.gatling.javaapi.core.CoreDsl.constantUsersPerSec;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.feed;
import static io.gatling.javaapi.core.CoreDsl.global;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * Base load, a short spike well above capacity, then base load again.
 * <p>
 * The interesting number is not the latency during the spike - that is
 * expected to be bad - but in the "after" phase: requests that queued in the
 * connection pool keep the service slow after the spike is gone. Requests are
 * named by phase so the report separates the three.
 */
public class SpikeSimulation extends OrdersSimulation {

    {
        int base = intProperty("load.rate", 50);
        int peak = intProperty("load.peakRate", 400);
        int baseSeconds = intProperty("load.baseSeconds", 20);
        int peakSeconds = intProperty("load.peakSeconds", 10);
        int afterSeconds = intProperty("load.afterSeconds", 30);

        setUp(scenario("spike")
                .exec(session -> {
                    double t = elapsedSeconds();
                    String phase = t < warmupSeconds() ? "0 warm-up"
                            : t < warmupSeconds() + baseSeconds ? "1 before"
                            : t < warmupSeconds() + baseSeconds + peakSeconds ? "2 peak" : "3 after";
                    return session.set("phase", phase);
                })
                .exec(feed(requests()))
                .exec(history("history #{phase}"))
                .injectOpen(
                        constantUsersPerSec(base).during(warmupSeconds() + baseSeconds),
                        constantUsersPerSec(peak).during(peakSeconds),
                        constantUsersPerSec(base).during(afterSeconds)))
                .protocols(httpProtocol)
                // the spike may hurt, but it must not turn into errors
                .assertions(global().failedRequests().percent().lt(1.0));
    }
}
