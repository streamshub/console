package com.github.streamshub.systemtests.upgrade;

import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import org.junit.jupiter.api.Tag;

import com.github.streamshub.systemtests.Environment;
import com.github.streamshub.systemtests.constants.Constants;
import com.github.streamshub.systemtests.constants.TestTags;
import com.github.streamshub.systemtests.setup.console.OlmConfig;
import com.github.streamshub.systemtests.utils.WaitUtils;

import io.fabric8.kubernetes.api.model.EnvVar;

@Tag(TestTags.OLM_UPGRADE)
class OlmWatchedNamespacesUpgradeST extends AbstractWatchedNamespacesUpgradeST {
    private static final Logger LOGGER = LogManager.getLogger(OlmWatchedNamespacesUpgradeST.class);

    private OlmConfig olmConfig;
    private OlmVersionModificationData olmVersionData;

    @Override
    protected void installOldOperator(List<EnvVar> env) {
        olmConfig = new OlmConfig(Constants.CO_NAMESPACE);
        olmVersionData = olmConfig.getUpgradeData();
        LOGGER.info("Installing the old Console Operator '{}' through OLM on channel '{}'",
                olmVersionData.getOldOperatorVersion(), olmVersionData.getOldOlmChannel());

        olmConfig.setChannelName(olmVersionData.getOldOlmChannel());
        olmConfig.setWatchAllNamespaces(false);
        olmConfig.setExtraEnv(env);
        consoleOperatorSetup.setInstallConfig(olmConfig);
        consoleOperatorSetup.install(true);
    }

    @Override
    protected void upgradeOperator(List<EnvVar> env) {
        LOGGER.info("Upgrading the Console Operator to channel '{}'", olmVersionData.getNewOlmChannel());
        olmConfig.setExtraEnv(env);
        olmConfig.updateChannel(olmVersionData.getNewOlmChannel());
    }

    @Override
    protected void awaitNewOperatorVersion() {
        WaitUtils.waitForConsoleDeploymentToReachVersion(Constants.CO_NAMESPACE, Environment.CONSOLE_OLM_PACKAGE_NAME,
                olmVersionData.getNewOperatorVersion(),
                deployment -> deployment.getMetadata().getName().replace(Environment.CONSOLE_OLM_PACKAGE_NAME + "-v", ""));
        olmConfig.refreshDeploymentName();
    }

    @Override
    protected boolean isYamlInstall() {
        return false;
    }
}
