package io.github.zuyanh445.nexus.combat;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.combat.engine.CombatEngine;
import io.github.zuyanh445.nexus.combat.engine.CombatLimits;
import io.github.zuyanh445.nexus.combat.engine.CombatModule;
import io.github.zuyanh445.nexus.combat.paper.PaperCombatTargetAdapter;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;

/** NexusCombat M2.1 Paper plugin entry point. */
public final class NexusCombatPlugin extends JavaPlugin {

    private CombatModule module;
    private PaperCombatTargetAdapter adapter;

    @Override
    public void onEnable() {
        NexusApi api = getServer().getServicesManager().load(NexusApi.class);
        if (api == null) {
            getLogger().severe(
                    "NexusCore API service is not available; NexusCombat cannot enable.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            adapter = new PaperCombatTargetAdapter(this);
            CombatEngine engine = new CombatEngine(
                    api.events(), getLogger(), adapter, CombatLimits.defaults());
            module = new CombatModule(
                    api, engine, getDataFolder().toPath().resolve("profiles"), getLogger());
            module.start();
        } catch (RuntimeException error) {
            getLogger().log(Level.SEVERE, "Failed to enable NexusCombat", error);
            closeQuietly();
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info("NexusCombat enabled. Loading combat profiles asynchronously.");
    }

    @Override
    public void onDisable() {
        closeQuietly();
        getLogger().info("NexusCombat disabled.");
    }

    private void closeQuietly() {
        CombatModule currentModule = module;
        module = null;
        if (currentModule != null) {
            try {
                currentModule.close();
            } catch (RuntimeException error) {
                getLogger().log(Level.WARNING, "Failed to close NexusCombat module", error);
            }
        }
        PaperCombatTargetAdapter currentAdapter = adapter;
        adapter = null;
        if (currentAdapter != null) {
            try {
                currentAdapter.close();
            } catch (RuntimeException error) {
                getLogger().log(Level.WARNING, "Failed to close NexusCombat adapter", error);
            }
        }
    }
}
