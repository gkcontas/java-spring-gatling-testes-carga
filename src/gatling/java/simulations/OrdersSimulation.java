package simulations;

import static io.gatling.javaapi.core.CoreDsl.StringBody;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.feed;
import static io.gatling.javaapi.core.CoreDsl.jmesPath;
import static io.gatling.javaapi.core.CoreDsl.percent;
import static io.gatling.javaapi.core.CoreDsl.randomSwitch;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;

/**
 * Shared protocol, data and requests for every scenario.
 * <p>
 * Everything that changes between runs comes from {@code -Pload.*} properties
 * forwarded by the build, so the same versioned scenario is pointed at
 * different versions of the application without editing code.
 */
abstract class OrdersSimulation extends Simulation {

    /** Set in {@link #before()}, right before injection starts. */
    private static volatile long startNanos = System.nanoTime();

    /**
     * Connections are shared between virtual users: the clients of this API
     * are other services with a connection pool, not browsers. Without it every
     * virtual user opens its own TCP connection and the test measures
     * handshakes.
     */
    protected final HttpProtocolBuilder httpProtocol = http
            .baseUrl(property("load.baseUrl", "http://localhost:8080"))
            .acceptHeader("application/json")
            .contentTypeHeader("application/json")
            .shareConnections();

    @Override
    public void before() {
        startNanos = System.nanoTime();
    }

    protected static double elapsedSeconds() {
        return (System.nanoTime() - startNanos) / 1e9;
    }

    /**
     * Seconds at the start of every run whose requests are named apart and kept
     * out of the assertions. The server is not the only cold JVM: the load
     * generator is a fresh process on every run, and its first seconds inflate
     * the percentiles even against a warm server.
     */
    protected static int warmupSeconds() {
        return intProperty("load.warmupSeconds", 10);
    }

    protected static boolean warmingUp() {
        return elapsedSeconds() < warmupSeconds();
    }

    /**
     * Customers are drawn at random over the whole seeded range: hitting the
     * same id every time measures the database cache, not the query. The
     * generator is seeded, so two runs send the same sequence of customers and
     * their numbers are comparable. Gatling pulls from feeders concurrently, so
     * access is synchronized.
     */
    protected static Iterator<Map<String, Object>> requests() {
        int customers = intProperty("load.customers", 2000);
        Random random = new Random(longProperty("load.seed", 49L));
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return true;
            }

            @Override
            public synchronized Map<String, Object> next() {
                return Map.of(
                        "customerId", 1 + random.nextInt(customers),
                        // most people look at the first page of their history
                        "page", random.nextInt(10) < 8 ? 0 : 1,
                        "sku", 1 + random.nextInt(5000),
                        "quantity", 1 + random.nextInt(5),
                        "price", 100 + random.nextInt(20_000));
            }
        };
    }

    /** The request under study: one page of a customer's order history. */
    protected static ChainBuilder history(String name) {
        return exec(http(name)
                .get("/api/customers/#{customerId}/orders?page=#{page}&size=20")
                .check(status().is(200), jmesPath("content").exists()));
    }

    protected static ChainBuilder placeOrder(String name) {
        return exec(http(name)
                .post("/api/orders")
                .body(StringBody("""
                        {"customerId": #{customerId},
                         "items": [{"sku": "SKU-#{sku}", "quantity": #{quantity}, "unitPriceCents": #{price}}]}
                        """))
                .check(status().is(201)));
    }

    /**
     * Nine reads for each write, the shape of an order-history screen.
     * Requests sent during the warm-up are named "warm-up ..." so the report
     * and the assertions can tell them apart.
     */
    protected static ChainBuilder mixed() {
        return exec(session -> session.set("tag", warmingUp() ? "warm-up " : ""))
                .feed(requests())
                .exec(randomSwitch().on(
                        percent(90.0).then(history("#{tag}history")),
                        percent(10.0).then(placeOrder("#{tag}place order"))));
    }

    protected static int intProperty(String name, int fallback) {
        String value = System.getProperty(name);
        return value == null || value.isBlank() ? fallback : Integer.parseInt(value.trim());
    }

    protected static long longProperty(String name, long fallback) {
        String value = System.getProperty(name);
        return value == null || value.isBlank() ? fallback : Long.parseLong(value.trim());
    }

    protected static String property(String name, String fallback) {
        String value = System.getProperty(name);
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
