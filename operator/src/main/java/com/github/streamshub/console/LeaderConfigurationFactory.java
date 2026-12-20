package com.github.streamshub.console;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.fabric8.kubernetes.client.extended.leaderelection.LeaderCallbacks;
import io.javaoperatorsdk.operator.api.config.LeaderElectionConfiguration;
import io.javaoperatorsdk.operator.api.config.LeaderElectionConfigurationBuilder;

@ApplicationScoped
public class LeaderConfigurationFactory {

    public static final String LEASE_NAME = "streamshub-console-operator-lease";

    @Inject
    @ConfigProperty(name = "console.operator.lease-identity")
    private Optional<String> leaseIdentity;

    private final AtomicBoolean leader = new AtomicBoolean(false);

    @Produces
    @ApplicationScoped
    public LeaderElectionConfiguration buildLeaderElectionConfiguration() {
        return LeaderElectionConfigurationBuilder.aLeaderElectionConfiguration(LEASE_NAME)
                // Identity defaults to the host name, which in Kube will be the Pod name
                .withIdentity(leaseIdentity.orElse(null))
                .withLeaderCallbacks(new LeaderCallbacks(() -> leader.set(true), () -> leader.set(false), id -> { }))
                .build();
    }

    /**
     * Whether this pod holds the lease. Only meaningful when leader election is active, which
     * the Quarkus Operator SDK limits to the profiles in
     * {@code quarkus.operator-sdk.activate-leader-election-for-profiles}.
     */
    public boolean isLeader() {
        return leader.get();
    }
}
