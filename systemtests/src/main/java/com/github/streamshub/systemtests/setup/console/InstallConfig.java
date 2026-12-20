package com.github.streamshub.systemtests.setup.console;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import com.github.streamshub.systemtests.Environment;

import io.fabric8.kubernetes.api.model.EnvVar;

public abstract class InstallConfig {
    public static final String WATCH_NAMESPACES_ENV = "CONSOLE_WATCH_NAMESPACES";
    public static final String AUDIT_INTERVAL_ENV = "CONSOLE_AUDIT_INTERVAL";
    public static final String ALL_NAMESPACES = "JOSDK_ALL_NAMESPACES";
    /**
     * The operator's default delay before the first watched namespace audit run
     * ({@code console.audit.initial-delay}). Waits for the audit to report something soon after
     * an operator pod starts need to allow for it.
     */
    public static final long AUDIT_INITIAL_DELAY_MS = 60_000L;
    /**
     * Only the leader audits, and a pod that stops does not release the lease, so a new operator
     * pod can wait up to the lease duration (the operator SDK's default of 15s) before it audits.
     */
    public static final long LEASE_DURATION_MS = 15_000L;

    protected String deploymentName = Environment.CONSOLE_DEPLOYMENT_NAME;
    protected String deploymentNamespace;
    protected boolean watchAllNamespaces = true;
    protected List<EnvVar> extraEnv = List.of();

    protected InstallConfig(String namespace) {
        this.deploymentNamespace = namespace;
    }

    abstract void install();
    abstract void delete();
    abstract List<EnvVar> editEnv(UnaryOperator<List<EnvVar>> editor);

    public String getDeploymentName() {
        return deploymentName;
    }

    public String getDeploymentNamespace() {
        return deploymentNamespace;
    }

    public void setDeploymentNamespace(String deploymentNamespace) {
        this.deploymentNamespace = deploymentNamespace;
    }

    public void setDeploymentName(String deploymentName) {
        this.deploymentName = deploymentName;
    }

    public void setWatchAllNamespaces(boolean watchAllNamespaces) {
        this.watchAllNamespaces = watchAllNamespaces;
    }

    public void setExtraEnv(List<EnvVar> extraEnv) {
        this.extraEnv = extraEnv;
    }

    /**
     * Environment variables applied to the operator during installation. By default
     * the operator watches every namespace, which keeps the system tests on the
     * behaviour they were written against. Tests that exercise the watched
     * namespaces setting turn the default off and provide their own values through
     * {@link #setExtraEnv(List)}.
     */
    protected List<EnvVar> installEnv() {
        var env = new ArrayList<>(extraEnv);

        if (watchAllNamespaces
                && extraEnv.stream().noneMatch(e -> WATCH_NAMESPACES_ENV.equals(e.getName()))) {
            env.add(new EnvVar(WATCH_NAMESPACES_ENV, ALL_NAMESPACES, null));
        }

        return env;
    }
}
