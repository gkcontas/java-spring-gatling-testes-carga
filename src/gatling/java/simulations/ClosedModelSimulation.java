package simulations;

import static io.gatling.javaapi.core.CoreDsl.constantConcurrentUsers;
import static io.gatling.javaapi.core.CoreDsl.feed;
import static io.gatling.javaapi.core.CoreDsl.scenario;

/**
 * The same request with a closed model: a fixed number of users, each sending
 * the next request as soon as the previous one returns (a user that
 * finishes is replaced at once, so the concurrency stays constant).
 * <p>
 * It exists to be compared with the open model. A closed model slows itself
 * down when the server slows down - a stalled response also stalls the next
 * request that would have measured the stall (coordinated omission). The
 * latency it reports looks healthy while the throughput silently drops.
 */
public class ClosedModelSimulation extends OrdersSimulation {

    {
        int users = intProperty("load.users", 10);
        int duration = intProperty("load.duration", 60);

        setUp(scenario("closed model")
                .exec(session -> session.set("tag", warmingUp() ? "warm-up " : ""))
                .exec(feed(requests()))
                .exec(history("#{tag}history"))
                .injectClosed(constantConcurrentUsers(users).during(warmupSeconds() + duration)))
                .protocols(httpProtocol);
    }
}
