package io.streamshub.systemtests.constants;

/**
 * JUnit tags used to select groups of system tests with the Maven profiles defined in {@code systemtests/pom.xml}.
 *
 * <p>A test class or method can carry several tags. The levels are cumulative by convention:
 * every test that is tagged {@link #SMOKE} or {@link #ACCEPTANCE} is also tagged {@link #REGRESSION},
 * so the {@code regression} profile still runs the complete suite.</p>
 */
public class TestTags {
    /**
     * Quick checks that the Console deploys and its core functionality works.
     * Needs no components beyond Strimzi and the Console.
     */
    public static final String SMOKE = "smoke";
    /**
     * Functional coverage of the main Console pages and features.
     * Superset of {@link #SMOKE} in intent, but may need heavier test data.
     */
    public static final String ACCEPTANCE = "acceptance";
    /**
     * The complete suite, including tests that need additional components, such as Kafka Connect or Prometheus.
     */
    public static final String REGRESSION = "regression";
    public static final String OLM_UPGRADE = "olm-upgrade";
    public static final String YAML_UPGRADE = "yaml-upgrade";
}
