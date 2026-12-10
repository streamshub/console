package io.streamshub.console.config;

import java.util.List;

public interface Trustable extends Named {

    TrustStoreConfig getTrustStore();

    /**
     * TLS protocols (e.g. {@code TLSv1.3}) to enable for connections to this
     * endpoint, or {@code null} to use the {@link ConsoleConfig#getClientTls()
     * client TLS defaults}.
     */
    List<String> getProtocols();

    /**
     * TLS named groups (key exchange schemes) to enable for connections to this
     * endpoint, or {@code null} to use the {@link ConsoleConfig#getClientTls()
     * client TLS defaults}.
     */
    List<String> getNamedGroups();

}
