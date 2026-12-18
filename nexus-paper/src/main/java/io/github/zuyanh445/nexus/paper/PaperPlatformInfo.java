package io.github.zuyanh445.nexus.paper;

import java.util.Objects;
import org.bukkit.Server;

/** Immutable Paper server version snapshot captured on the main thread. */
public record PaperPlatformInfo(String serverName, String serverVersion, String minecraftVersion) {

    public PaperPlatformInfo {
        Objects.requireNonNull(serverName, "serverName");
        Objects.requireNonNull(serverVersion, "serverVersion");
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
    }

    public static PaperPlatformInfo capture(Server server) {
        Objects.requireNonNull(server, "server");
        return new PaperPlatformInfo(server.getName(), server.getVersion(), server.getMinecraftVersion());
    }
}
