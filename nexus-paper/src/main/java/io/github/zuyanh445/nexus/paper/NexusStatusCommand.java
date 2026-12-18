package io.github.zuyanh445.nexus.paper;

import com.mojang.brigadier.Command;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.bukkit.plugin.Plugin;

/**
 * Registers the M0 {@code /nexus status} command through Paper's lifecycle API.
 *
 * <p>Paper plugins register commands with Brigadier, not through a command list
 * in {@code paper-plugin.yml}. The command runs on the server thread and reads
 * an immutable status snapshot from the supplier.</p>
 */
public final class NexusStatusCommand {

    public static final String PERMISSION = "nexus.command.status";
    public static final String DESCRIPTION = "Shows NexusCore status.";

    private NexusStatusCommand() {
    }

    /** Registers the command handler on the plugin's Paper lifecycle manager. */
    public static void register(Plugin plugin, Supplier<List<String>> statusLines) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(statusLines, "statusLines");
        plugin.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(
                        Commands.literal("nexus")
                                .requires(source -> source.getSender().hasPermission(PERMISSION))
                                .then(Commands.literal("status")
                                        .executes(context -> {
                                            List<String> lines = Objects.requireNonNull(
                                                    statusLines.get(), "statusLines returned null");
                                            for (String line : lines) {
                                                context.getSource().getSender().sendPlainMessage(line);
                                            }
                                            return Command.SINGLE_SUCCESS;
                                        })
                                        .build())
                                .build(),
                        DESCRIPTION));
    }
}
