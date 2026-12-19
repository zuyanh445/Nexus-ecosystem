package io.github.zuyanh445.nexus.skills;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.skills.engine.SkillEngine;
import io.github.zuyanh445.nexus.skills.engine.SkillsModule;
import io.github.zuyanh445.nexus.skills.paper.BukkitSkillEnvironment;
import io.github.zuyanh445.nexus.skills.paper.BukkitSkillScheduler;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;

/** NexusSkills M1 Paper plugin entry point. */
public final class NexusSkillsPlugin extends JavaPlugin {

    private SkillsModule module;

    @Override
    public void onEnable() {
        NexusApi api = getServer().getServicesManager().load(NexusApi.class);
        if (api == null) {
            getLogger().severe("NexusCore API service is not available; NexusSkills cannot enable.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        SkillEngine engine;
        try {
            engine = new SkillEngine(
                    SkillLimits.defaults(),
                    new BukkitSkillScheduler(this),
                    new BukkitSkillEnvironment(getServer()),
                    ThreadLocalRandom.current());
            module = new SkillsModule(api, engine, getDataFolder().toPath().resolve("skills"), getLogger());
            module.start();
        } catch (RuntimeException error) {
            getLogger().log(Level.SEVERE, "Failed to enable NexusSkills", error);
            if (module != null) {
                module.close();
                module = null;
            }
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getLogger().info("NexusSkills enabled. Loading skill definitions asynchronously.");
    }

    @Override
    public void onDisable() {
        SkillsModule current = module;
        module = null;
        if (current != null) {
            current.close();
        }
        getLogger().info("NexusSkills disabled.");
    }
}
