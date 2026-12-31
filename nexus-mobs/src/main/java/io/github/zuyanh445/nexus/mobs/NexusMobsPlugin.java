package io.github.zuyanh445.nexus.mobs;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.mobs.engine.MobEngine;
import io.github.zuyanh445.nexus.mobs.engine.MobLimits;
import io.github.zuyanh445.nexus.mobs.engine.MobModule;
import io.github.zuyanh445.nexus.mobs.paper.PaperMobPlatform;
import io.github.zuyanh445.nexus.mobs.runtime.MobRuntimeLimits;
import io.github.zuyanh445.nexus.mobs.runtime.MobRuntimeService;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;

/** NexusMobs M2.2-2 Paper plugin entry point. */
public final class NexusMobsPlugin extends JavaPlugin {

    private MobModule module;
    private MobRuntimeService runtime;
    private PaperMobPlatform platform;

    @Override
    public void onEnable() {
        NexusApi api = getServer().getServicesManager().load(NexusApi.class);
        if (api == null) {
            getLogger().severe(
                    "NexusCore API service is not available; NexusMobs cannot enable.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            MobEngine engine = new MobEngine(MobLimits.defaults());
            platform = new PaperMobPlatform(this, getLogger());
            runtime = new MobRuntimeService(
                    api,
                    engine::definition,
                    platform,
                    MobRuntimeLimits.defaults(),
                    getLogger());
            engine.attachRuntime(runtime);
            platform.bind(runtime);
            module = new MobModule(
                    api, engine, getDataFolder().toPath().resolve("mobs"), getLogger());
            module.start();
        } catch (RuntimeException error) {
            getLogger().log(Level.SEVERE, "Failed to enable NexusMobs", error);
            closeQuietly();
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info(
                "NexusMobs enabled. Loading mob definitions asynchronously; runtime ready.");
    }

    @Override
    public void onDisable() {
        closeQuietly();
        getLogger().info("NexusMobs disabled.");
    }

    private void closeQuietly() {
        MobModule currentModule = module;
        module = null;
        if (currentModule != null) {
            try {
                currentModule.close();
            } catch (RuntimeException error) {
                getLogger().log(Level.WARNING, "Failed to close NexusMobs module", error);
            }
        }
        MobRuntimeService currentRuntime = runtime;
        runtime = null;
        if (currentRuntime != null) {
            try {
                currentRuntime.close();
            } catch (RuntimeException error) {
                getLogger().log(Level.WARNING, "Failed to close NexusMobs runtime", error);
            }
        }
        PaperMobPlatform currentPlatform = platform;
        platform = null;
        if (currentPlatform != null) {
            try {
                currentPlatform.close();
            } catch (RuntimeException error) {
                getLogger().log(Level.WARNING, "Failed to close NexusMobs platform", error);
            }
        }
    }
}
