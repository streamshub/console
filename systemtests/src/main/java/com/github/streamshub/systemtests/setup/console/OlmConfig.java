package com.github.streamshub.systemtests.setup.console;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import org.apache.logging.log4j.Logger;

import com.github.streamshub.systemtests.Environment;
import com.github.streamshub.systemtests.constants.Constants;
import com.github.streamshub.systemtests.exceptions.OperatorSdkNotInstalledException;
import com.github.streamshub.systemtests.logs.LogWrapper;
import com.github.streamshub.systemtests.utils.WaitUtils;
import com.github.streamshub.systemtests.utils.resourceutils.ClusterUtils;
import com.github.streamshub.systemtests.utils.resourceutils.ResourceUtils;

import io.fabric8.kubernetes.api.model.EnvVar;
import io.fabric8.kubernetes.api.model.apiextensions.v1.CustomResourceDefinition;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.openshift.api.model.operatorhub.v1.OperatorGroup;
import io.fabric8.openshift.api.model.operatorhub.v1.OperatorGroupBuilder;
import io.fabric8.openshift.api.model.operatorhub.v1alpha1.ClusterServiceVersion;
import io.fabric8.openshift.api.model.operatorhub.v1alpha1.Subscription;
import io.fabric8.openshift.api.model.operatorhub.v1alpha1.SubscriptionBuilder;
import io.fabric8.openshift.api.model.operatorhub.v1alpha1.SubscriptionConfig;
import io.skodjob.kubetest4j.resources.KubeResourceManager;

public class OlmConfig extends InstallConfig {
    private static final Logger LOGGER = LogWrapper.getLogger(OlmConfig.class);
    private String olmAppBundlePrefix = Environment.CONSOLE_DEPLOYMENT_NAME;
    private String packageName = Environment.CONSOLE_OLM_PACKAGE_NAME;
    private String catalogSourceName = Environment.CONSOLE_OLM_CATALOG_SOURCE_NAME;
    private String catalogSourceNamespace = Environment.CONSOLE_OLM_CATALOG_SOURCE_NAMESPACE;
    private String channelName = Environment.CONSOLE_OLM_CHANNEL_NAME;
    private String subscriptionName = Constants.CONSOLE_OLM_SUBSCRIPTION_NAME;

    public OlmConfig(String namespace) {
        super(namespace);
        LOGGER.info("Console Operator will be installed using OLM");
        if (!ClusterUtils.isOcp() &&
            ResourceUtils.getKubeResource(CustomResourceDefinition.class, "subscriptions.operators.coreos.com") == null) {
            throw new OperatorSdkNotInstalledException("Operator SDK is not installed on the current cluster. Cannot install Console Operator using subscriptions");
        }
    }

    @Override
    public void install() {
        KubeResourceManager.get().createOrUpdateResourceWithWait(getOlmOperatorGroup());
        KubeResourceManager.get().createOrUpdateResourceWithWait(getOlmSubscription());

        WaitUtils.waitForDeploymentWithPrefixIsReady(deploymentNamespace, olmAppBundlePrefix);

        // Get and set the deployment full name from known OLM bundle prefix
        deploymentName = ResourceUtils.listKubeResourcesByPrefix(Deployment.class, deploymentNamespace, olmAppBundlePrefix)
            .getFirst()
            .getMetadata()
            .getName();
    }

    @Override
    public void delete() {
        KubeResourceManager.get().deleteResourceWithWait(getOlmOperatorGroup());
        KubeResourceManager.get().deleteResourceWithWait(getOlmSubscription());
        List<Deployment> deploymentList = ResourceUtils.listKubeResourcesByPrefix(Deployment.class, deploymentNamespace, deploymentName);
        if (!deploymentList.isEmpty()) {
            // delete csv
            String csvFullName = ResourceUtils.listKubeResourcesByPrefix(ClusterServiceVersion.class, deploymentNamespace, packageName).getFirst().getMetadata().getName();
            ClusterServiceVersion csv = ResourceUtils.getKubeResource(ClusterServiceVersion.class, deploymentNamespace, csvFullName);
            KubeResourceManager.get().deleteResourceWithWait(csv);
            KubeResourceManager.get().deleteResourceWithWait(deploymentList.getFirst());
        }
    }

    @Override
    List<EnvVar> editEnv(UnaryOperator<List<EnvVar>> editor) {
        AtomicReference<List<EnvVar>> result = new AtomicReference<>();

        ResourceUtils.editKubeResource(Subscription.class, deploymentNamespace, subscriptionName, sub -> {
            var env = editor.apply(Optional.ofNullable(sub.getSpec().getConfig())
                    .map(SubscriptionConfig::getEnv)
                    .orElseGet(Collections::emptyList));
            result.set(env);

            return new SubscriptionBuilder(sub)
                    .editSpec()
                        .editOrNewConfig()
                            .withEnv(env)
                        .endConfig()
                    .endSpec()
                    .build();
        });

        return result.get();
    }

    public void setChannelName(String channelName) {
        this.channelName = channelName;
    }

    private Subscription getOlmSubscription() {
        var env = installEnv();

        SubscriptionBuilder builder = new SubscriptionBuilder()
            .editMetadata()
                .withNamespace(deploymentNamespace)
                .withName(subscriptionName)
            .endMetadata()
            .editSpec()
                .withName(packageName)
                .withSource(catalogSourceName)
                .withInstallPlanApproval("Automatic")
                .withChannel(channelName)
                .withSourceNamespace(catalogSourceNamespace)
            .endSpec();

        if (!env.isEmpty()) {
            builder = builder
                .editSpec()
                    .editOrNewConfig()
                        .withEnv(env)
                    .endConfig()
                .endSpec();
        }

        return builder.build();
    }

    private OperatorGroup getOlmOperatorGroup() {
        return new OperatorGroupBuilder()
            .withNewMetadata()
                .withName("streamshub-operators")
                .withNamespace(deploymentNamespace)
            .endMetadata()
            .withNewSpec()
                .withTargetNamespaces(Collections.emptyList())
                .withUpgradeStrategy("Default")
            .endSpec()
            .build();
    }
}
