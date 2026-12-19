package com.github.streamshub.systemtests.upgrade;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.github.streamshub.systemtests.Environment;
import com.github.streamshub.systemtests.exceptions.SetupException;
import com.github.streamshub.systemtests.utils.FileUtils;

public class VersionModificationDataLoader {
    public enum InstallType {
        YAML
    }

    private static final Logger LOGGER = LogManager.getLogger(VersionModificationDataLoader.class);
    public static final String PER_CONTROLLER_NAMESPACES_ENV = "QUARKUS_OPERATOR_SDK_CONTROLLERS_CONSOLERECONCILER_NAMESPACES";

    // Output produced by a normal build, which .github/workflows/release.yml turns into the release operator YAML bundle with GENERATE_INSTALL_SCRIPT.
    private static final String OPERATOR_KUBERNETES_DIR = System.getProperty("user.dir") + "/../operator/target/kubernetes/";
    private static final Path GENERATE_INSTALL_SCRIPT = Paths.get(System.getProperty("user.dir"), "..", "operator", "bin", "generate-non-olm-install.sh");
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
        Path localInstall;
        try {
            actualVersion = extractOperatorVersionLabel(Files.readString(OPERATOR_RESOURCES_FILE));
            localInstall = generateLocalInstall();
        } catch (IOException e) {
            throw new SetupException("Failed to read local Console Operator build output or generate the YAML install from it", e);
        }

        if (!newOperatorVersion.equals(actualVersion)) {
            throw new SetupException(String.format("Local Console Operator build output at '%s' has version '%s' " +
             "but the expected new operator version is '%s'. Rebuild the operator module for the expected version.",
             OPERATOR_RESOURCES_FILE, actualVersion, newOperatorVersion));
        }

        return localInstall.toAbsolutePath().toString();
    }

    /**
     * Generates the operator YAML install from the local build output with the script the
     * release and the systemtests workflow use, so the upgrade tests install the same manifest
     * that is shipped (including the removal of the per-controller namespaces variable).
     */
    private static Path generateLocalInstall() throws IOException {
        Path install = Files.createTempFile("streamshub-console-operator", ".yaml", FileUtils.getDefaultPosixFilePermissions());
        install.toFile().deleteOnExit();

        Process process = new ProcessBuilder(GENERATE_INSTALL_SCRIPT.toString())
                .redirectOutput(install.toFile())
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();

        try {
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new SetupException(String.format("%s failed with exit code %d", GENERATE_INSTALL_SCRIPT, exitCode));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SetupException("Interrupted while running " + GENERATE_INSTALL_SCRIPT, e);
        }

        LOGGER.info("Generated local operator YAML install with {}: {}", GENERATE_INSTALL_SCRIPT, install);
        return install;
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
