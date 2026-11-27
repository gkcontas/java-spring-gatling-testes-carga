plugins {
    java
    id("org.springframework.boot") version "3.5.3"
    id("io.spring.dependency-management") version "1.1.7"
    id("io.gatling.gradle") version "3.14.3"
}

group = "com.gkcontas"
version = "1.0.0"
description = "Load tests versioned with the code: Gatling load, ramp and spike scenarios, thresholds that fail the run, comparable reports and a measured optimization"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The report tooling (summary and baseline comparison) lives next to the
// simulations and has its own unit tests. They do not need the Gatling runtime,
// only the tool's classes, so the source set does not inherit Gatling's
// configurations.
val reportTest: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets["gatling"].output
    runtimeClasspath += sourceSets["gatling"].output
}

dependencies {
    // used directly by the report tool; declared instead of relied on transitively
    "gatlingImplementation"("com.fasterxml.jackson.core:jackson-databind")

    "reportTestImplementation"("com.fasterxml.jackson.core:jackson-databind")
    "reportTestImplementation"("org.springframework.boot:spring-boot-starter-test")
    "reportTestRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}

dependencyManagement {
    imports {
        mavenBom("org.testcontainers:testcontainers-bom:1.21.4")
    }
}

// Gatling 3.14 runs on Netty 4.2, but the Spring Boot BOM pins Netty to 4.1 in
// every configuration, Gatling's included. The override is scoped to the
// Gatling configurations: the load generator and the service under test have
// no reason to share library versions.
configurations.matching { it.name.startsWith("gatling") }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "io.netty" && !requested.name.startsWith("netty-tcnative")) {
            useVersion("4.2.1.Final")
            because("Gatling 3.14 requires Netty 4.2; the Spring Boot BOM pins 4.1")
        }
    }
}

// The plugin forks the load generator with the Gradle daemon's Java, not this
// project's toolchain. The generator needs nothing from Java 21, so it is
// compiled to 17 and runs on whatever the daemon provides; the application
// under test stays on 21.
tasks.named<JavaCompile>("compileGatlingJava") {
    options.release = 17
}

tasks.withType<JavaCompile> {
    options.compilerArgs.add("-Xlint:deprecation")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// The simulations read rates, durations and thresholds from system properties,
// so one versioned scenario runs against any version of the application.
// The plugin forks its own JVM: -Pload.* on the command line has to be
// forwarded explicitly, keeping the plugin's own defaults.
gatling {
    val forwarded = project.properties
        .filterKeys { it.startsWith("load.") }
        .mapValues { it.value as Any }
    systemProperties = systemProperties + forwarded
}

val reportTestTask = tasks.register<Test>("reportTest") {
    description = "Unit tests of the load report tooling."
    group = "verification"
    testClassesDirs = reportTest.output.classesDirs
    classpath = reportTest.runtimeClasspath
    useJUnitPlatform()
}

tasks.named("check") {
    dependsOn(reportTestTask)
}

val gatlingReports = layout.buildDirectory.dir("reports/gatling")

fun loadProperty(name: String, fallback: String): String =
    (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() } ?: fallback

// Turns the newest report of a simulation into a summary JSON that can be
// versioned as a baseline:
//   ./gradlew gatlingSummary -Pload.simulation=LoadSimulation -Pload.summary=load-baselines/load.json
tasks.register<JavaExec>("gatlingSummary") {
    description = "Extracts the statistics of the newest Gatling report into a summary JSON."
    group = "gatling"
    classpath = sourceSets["gatling"].runtimeClasspath
    mainClass = "reports.LoadReport"
    argumentProviders.add(CommandLineArgumentProvider {
        val simulation = loadProperty("load.simulation", "LoadSimulation")
        listOf(
            "summary",
            loadProperty("load.report", gatlingReports.get().asFile.path),
            simulation,
            loadProperty("load.summary", "build/load-summaries/${simulation.lowercase()}.json"))
    })
}

// Compares the newest run (or -Pload.current) against a stored baseline and
// fails when p95 regressed beyond the tolerance:
//   ./gradlew gatlingCompare -Pload.baseline=load-baselines/load.json -Pload.maxRegressionPct=20
tasks.register<JavaExec>("gatlingCompare") {
    description = "Compares a Gatling run against a baseline and fails on a p95 regression."
    group = "gatling"
    classpath = sourceSets["gatling"].runtimeClasspath
    mainClass = "reports.LoadReport"
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "compare",
            loadProperty("load.baseline", "load-baselines/loadsimulation.json"),
            loadProperty("load.current", gatlingReports.get().asFile.path),
            loadProperty("load.maxRegressionPct", "20"),
            loadProperty("load.minDeltaMs", "5"),
            loadProperty("load.simulation", "LoadSimulation"))
    })
}
