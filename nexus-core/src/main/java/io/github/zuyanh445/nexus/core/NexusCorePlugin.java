package io.github.zuyanh445.nexus.core;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.paper.IntegrationState;
import io.github.zuyanh445.nexus.paper.NexusStatusCommand;
import io.github.zuyanh445.nexus.paper.PaperIntegrationDetector;
import io.github.zuyanh445.nexus.paper.PaperPlatformInfo;
import java.util.List;
import java.util.Map;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/** NexusCore M0 Paper plugin entry point. */
public final class NexusCorePlugin extends JavaPlugin {

    public static final List<String> OPTIONAL_INTEGRATIONS = List.of("MythicMobs", "MMOItems");

    private CoreRuntime runtime;
    private NexusApi registeredApi;
    private Permission statusPermission;
    private boolean apiRegistered;

    @Override
    public void onEnable() {
        PaperPlatformInfo platform = PaperPlatformInfo.capture(getServer());
        Map<String, IntegrationState> integrationStates =
                PaperIntegrationDetector.detect(getServer().getPluginManager(), OPTIONAL_INTEGRATIONS);
        runtime = new CoreRuntime(
                getLogger(),
                getDataFolder().toPath(),
                () -> NexusCorePlugin.class.getClassLoader().getResourceAsStream("config.yml"),
                NexusCorePlugin.class,
                platform,
                integrationStates,
                getPluginMeta().getVersion());

        registeredApi = runtime.api();
        getServer().getServicesManager().register(NexusApi.class, registeredApi, this, ServicePriority.Normal);
        apiRegistered = true;

        statusPermission = new Permission(
                NexusStatusCommand.PERMISSION,
                "Allows use of /nexus status.",
                PermissionDefault.OP);
        getServer().getPluginManager().addPermission(statusPermission);

        NexusStatusCommand.register(this, runtime::statusLines);
        runtime.start();
        getLogger().info("NexusCore enabled. Configuration and storage are starting asynchronously.");
    }

    @Override
    public void onDisable() {
        if (runtime != null) {
            runtime.stop();
        }
        if (statusPermission != null) {
            getServer().getPluginManager().removePermission(statusPermission);
            statusPermission = null;
        }
        if (apiRegistered) {
            getServer().getServicesManager().unregister(NexusApi.class, registeredApi);
            apiRegistered = false;
        }
        getLogger().info("NexusCore disabled.");
    }
}
