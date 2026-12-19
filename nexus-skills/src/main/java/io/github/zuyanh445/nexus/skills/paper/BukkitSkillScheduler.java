package io.github.zuyanh445.nexus.skills.paper;

import io.github.zuyanh445.nexus.skills.engine.SkillScheduler;
import java.util.Objects;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Paper scheduler adapter. Runs and delays tasks through the plugin scheduler
 * on the server thread.
 */
public final class BukkitSkillScheduler implements SkillScheduler {

    private final Plugin plugin;

    public BukkitSkillScheduler(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public boolean isMainThread() {
        return plugin.getServer().isPrimaryThread();
    }

    @Override
    public void runOnMain(Runnable task) {
        Objects.requireNonNull(task, "task");
        plugin.getServer().getScheduler().runTask(plugin, task);
    }

    @Override
    public ScheduledHandle scheduleOnMain(Runnable task, long delayTicks) {
        Objects.requireNonNull(task, "task");
        BukkitTask scheduled = plugin.getServer().getScheduler().runTaskLater(plugin, task, delayTicks);
        return scheduled::cancel;
    }

    @Override
    public long currentTick() {
        return plugin.getServer().getCurrentTick();
    }
}
