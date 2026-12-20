package com.github.streamshub.systemtests.upgrade;

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import org.junit.jupiter.api.Tag;

import com.github.streamshub.systemtests.Environment;
import com.github.streamshub.systemtests.constants.Constants;
import com.github.streamshub.systemtests.constants.Labels;
import com.github.streamshub.systemtests.constants.TestTags;
import com.github.streamshub.systemtests.setup.console.YamlConfig;
import com.github.streamshub.systemtests.utils.WaitUtils;

import io.fabric8.kubernetes.api.model.EnvVar;

@Tag(TestTags.YAML_UPGRADE)
class YamlWatchedNamespacesUpgradeST extends AbstractWatchedNamespacesUpgradeST {
    private static final Logger LOGGER = LogManager.getLogger(YamlWatchedNamespacesUpgradeST.class);

    private final YamlVersionModificationData yamlVersionData =
            new VersionModificationDataLoader(VersionModificationDataLoader.InstallType.YAML).getYamlUpgradeData();

    @Override
    protected void installOldOperator(List<EnvVar> env) {
        LOGGER.info("Installing the old Console Operator '{}' from YAML manifest URL: {}",
                yamlVersionData.getOldOperatorVersion(), yamlVersionData.getOldOperatorCrdsUrl());

        var yamlConfig = new YamlConfig(Constants.CO_NAMESPACE, yamlVersionData.getOldOperatorCrdsUrl());
        yamlConfig.setWatchAllNamespaces(false);
        yamlConfig.setExtraEnv(env);
        consoleOperatorSetup.setInstallConfig(yamlConfig);
        consoleOperatorSetup.install(true);
    }

    @Override
    protected void upgradeOperator(List<EnvVar> env) {
        LOGGER.info("Upgrading the Console Operator to '{}' from YAML manifest URL: {}",
                yamlVersionData.getNewOperatorVersion(), yamlVersionData.getNewOperatorCrdsUrl());

        var newYamlConfig = new YamlConfig(Constants.CO_NAMESPACE, yamlVersionData.getNewOperatorCrdsUrl());
        newYamlConfig.setWatchAllNamespaces(false);
        newYamlConfig.setExtraEnv(env);
        consoleOperatorSetup.setInstallConfig(newYamlConfig);
        // do not delete resources, the Console instances must survive the upgrade
        consoleOperatorSetup.install(false);
    }

    @Override
    protected void awaitNewOperatorVersion() {
        WaitUtils.waitForConsoleDeploymentToReachVersion(Constants.CO_NAMESPACE, Environment.CONSOLE_DEPLOYMENT_NAME,
                yamlVersionData.getNewOperatorVersion(),
                deployment -> deployment.getMetadata().getLabels().get(Labels.K8S_VERSION_LABEL));
    }

    @Override
    protected boolean isYamlInstall() {
        return true;
    }
}
