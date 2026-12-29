package io.github.zuyanh445.nexus.mobs;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.mobs.engine.MobEngine;
import io.github.zuyanh445.nexus.mobs.engine.MobLimits;
import io.github.zuyanh445.nexus.mobs.engine.MobModule;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;

/** NexusMobs M2.2-1 Paper plugin entry point. */
public final class NexusMobsPlugin extends JavaPlugin {

    private MobModule module;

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
            module = new MobModule(
                    api, engine, getDataFolder().toPath().resolve("mobs"), getLogger());
            module.start();
        } catch (RuntimeException error) {
            getLogger().log(Level.SEVERE, "Failed to enable NexusMobs", error);
            closeQuietly();
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info("NexusMobs enabled. Loading mob definitions asynchronously.");
    }

    @Override
    public void onDisable() {
        closeQuietly();
        getLogger().info("NexusMobs disabled.");
    }

    private void closeQuietly() {
        MobModule current = module;
        module = null;
        if (current != null) {
            try {
                current.close();
            } catch (RuntimeException error) {
                getLogger().log(Level.WARNING, "Failed to close NexusMobs module", error);
            }
        }
    }
}
