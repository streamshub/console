package io.streamshub.systemtests.upgrade;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import io.streamshub.systemtests.Environment;
import io.streamshub.systemtests.exceptions.SetupException;
import io.streamshub.systemtests.utils.FileUtils;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.skodjob.kubetest4j.resources.KubeResourceManager;

public class VersionModificationDataLoader {
    public enum InstallType {
        YAML
    }

    private static final Logger LOGGER = LogManager.getLogger(VersionModificationDataLoader.class);
    public static final String PER_CONTROLLER_NAMESPACES_ENV = "QUARKUS_OPERATOR_SDK_CONTROLLERS_CONSOLERECONCILER_NAMESPACES";

    // Output produced by a normal build in .github/workflows/release.yml, which joins the same two files into release operator YAML bundle.
    private static final String OPERATOR_KUBERNETES_DIR = System.getProperty("user.dir") + "/../operator/controller/target/kubernetes/";
    private static final Path OPERATOR_CRD_FILE = Paths.get(OPERATOR_KUBERNETES_DIR, "consoles.console.streamshub.github.com-v1.yml");
    private static final Path OPERATOR_RESOURCES_FILE = Paths.get(OPERATOR_KUBERNETES_DIR, "kubernetes.yml");

    private static final Pattern VERSION_LABEL_PATTERN = Pattern.compile("app\\.kubernetes\\.io/version:\\s*\"?([\\w.-]+)\"?");

    private YamlVersionModificationData yamlUpgradeData;

    public VersionModificationDataLoader(InstallType upgradeType) {
        LOGGER.info("Creating VersionModificationDataLoader for install type {}", upgradeType);
        if (upgradeType == InstallType.YAML) {
            loadYamlUpgradeData();
        }
    }

    private void loadYamlUpgradeData() {
        String oldOperatorVersion = Environment.OLD_CONSOLE_OPERATOR_VERSION;
        String oldOperatorCrdsUrl = Environment.OLD_CONSOLE_OPERATOR_CRDS_URL;
        String newOperatorVersion = Environment.getConsoleOperatorVersion(UnaryOperator.identity());
        String newOperatorCrdsUrl = resolveNewOperatorCrdsUrl(newOperatorVersion);

        this.yamlUpgradeData = new YamlVersionModificationData(oldOperatorVersion, newOperatorVersion, oldOperatorCrdsUrl, newOperatorCrdsUrl);
        LOGGER.info("Loaded Yaml upgrade data: operator version {} -> {}", oldOperatorVersion, newOperatorVersion);
    }

    static String resolveNewOperatorCrdsUrl(String newOperatorVersion) {
        if (Environment.NEW_CONSOLE_OPERATOR_CRDS_URL != null && !Environment.NEW_CONSOLE_OPERATOR_CRDS_URL.isBlank()) {
            LOGGER.info("Using NEW_CONSOLE_OPERATOR_CRDS_URL override: {}", Environment.NEW_CONSOLE_OPERATOR_CRDS_URL);
            return Environment.NEW_CONSOLE_OPERATOR_CRDS_URL;
        }

        String mergedPath = mergeLocalOperatorBundle(newOperatorVersion);
        LOGGER.info("NEW_CONSOLE_OPERATOR_CRDS_URL not set, using locally merged operator manifest: {}", mergedPath);
        return mergedPath;
    }

    private static String mergeLocalOperatorBundle(String newOperatorVersion) {
        if (Files.notExists(OPERATOR_CRD_FILE) || Files.notExists(OPERATOR_RESOURCES_FILE)) {
            throw new SetupException(String.format("Local Console Operator build output not found at '%s' and '%s. " +
             "Build the operator module first before running tests.", OPERATOR_CRD_FILE, OPERATOR_RESOURCES_FILE));
        }

        String actualVersion;
        Path mergedBundle;
        try {
            actualVersion = extractOperatorVersionLabel(Files.readString(OPERATOR_RESOURCES_FILE));
            mergedBundle = stripPerControllerNamespacesEnv(FileUtils.mergeYamlFiles(List.of(OPERATOR_CRD_FILE, OPERATOR_RESOURCES_FILE)));
        } catch (IOException e) {
            throw new SetupException("Failed to read/merge local Console Operator build output", e);
        }

        if (!newOperatorVersion.equals(actualVersion)) {
            throw new SetupException(String.format("Local Console Operator build output at '%s' has version '%s' " +
             "but the expected new operator version is '%s'. Rebuild the operator module for the expected version.",
             OPERATOR_RESOURCES_FILE, actualVersion, newOperatorVersion));
        }

        return mergedBundle.toAbsolutePath().toString();
    }

    /**
     * Removes the per-controller namespaces variable from the operator Deployment in the
     * merged bundle, matching what the release build does, so that it cannot override the
     * operator-wide namespaces set through CONSOLE_WATCH_NAMESPACES.
     */
    private static Path stripPerControllerNamespacesEnv(Path mergedBundle) throws IOException {
        var client = KubeResourceManager.get().kubeClient().getClient();

        List<HasMetadata> items;
        try (var input = Files.newInputStream(mergedBundle)) {
            items = client.load(input).items();
        }

        for (var item : items) {
            if (item instanceof Deployment deployment) {
                var containers = deployment.getSpec().getTemplate().getSpec().getContainers();

                if (!containers.isEmpty()) {
                    var container = containers.getFirst();
                    container.setEnv(container.getEnv().stream()
                            .filter(e -> !PER_CONTROLLER_NAMESPACES_ENV.equals(e.getName()))
                            .toList());
                }
            }
        }

        Path strippedBundle = Files.createTempFile("stripped-operator-bundle", ".yaml", FileUtils.getDefaultPosixFilePermissions());
        strippedBundle.toFile().deleteOnExit();

        try (var output = Files.newOutputStream(strippedBundle)) {
            output.write(client.getKubernetesSerialization().asYaml(items).getBytes(StandardCharsets.UTF_8));
        }

        LOGGER.info("Removed per-controller namespaces variable from local operator bundle: {}", strippedBundle);
        return strippedBundle;
    }

    /**
     * Extracts the value of the first {@code app.kubernetes.io/version} label found in the given YAML
     */
    static String extractOperatorVersionLabel(String yamlContent) {
        Matcher matcher = VERSION_LABEL_PATTERN.matcher(yamlContent);
        if (!matcher.find()) {
            throw new SetupException("Could not find an 'app.kubernetes.io/version' label in the locally built Console Operator YAML bundle");
        }
        return matcher.group(1);
    }

    public YamlVersionModificationData getYamlUpgradeData() {
        return yamlUpgradeData;
    }
}
