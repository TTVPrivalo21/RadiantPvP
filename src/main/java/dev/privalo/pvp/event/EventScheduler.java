package dev.privalo.pvp.event;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Launches KOTH and supply drops on their intervals, with warnings before each one. */
public final class EventScheduler {

    private final RadiantPvP plugin;
    private BukkitTask task;
    private long kothLeft;
    private long dropLeft;

    public EventScheduler(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    private YamlConfiguration config() {
        return plugin.eventsConfig();
    }

    public void reload() {
        kothLeft = Durations.seconds(config().getString("koth.every", "60m"), 3600);
        dropLeft = Durations.seconds(config().getString("supply-drop.every", "45m"), 2700);
        if (task != null) {
            task.cancel();
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    /** Seconds until the next automatic KOTH (-1 = disabled). */
    public long nextKoth() {
        return interval("koth.every") <= 0 ? -1 : kothLeft;
    }

    public long nextDrop() {
        return interval("supply-drop.every") <= 0 ? -1 : dropLeft;
    }

    private long interval(String path) {
        return Durations.seconds(config().getString(path, "0"), 0);
    }

    private void tick() {
        YamlConfiguration config = config();
        if (!config.getBoolean("scheduler.enabled", true)) {
            return;
        }
        boolean enoughPlayers = Bukkit.getOnlinePlayers().size() >= Math.max(0, config.getInt("scheduler.min-players", 2));
        Set<Long> warnings = new HashSet<>();
        List<Integer> configured = config.getIntegerList("scheduler.warnings");
        for (Integer warning : configured) {
            warnings.add((long) warning);
        }
        long kothInterval = interval("koth.every");
        if (kothInterval > 0 && !plugin.koth().active()) {
            kothLeft--;
            if (enoughPlayers && warnings.contains(kothLeft)) {
                plugin.msg().broadcast("koth-warning", "time", Text.time(kothLeft));
            }
            if (kothLeft <= 0) {
                kothLeft = kothInterval;
                if (enoughPlayers) {
                    String error = plugin.koth().start(null);
                    if (error != null && !error.equals("koth-already")) {
                        plugin.getLogger().fine("KOTH automático omitido: " + error);
                    }
                }
            }
        }
        long dropInterval = interval("supply-drop.every");
        if (dropInterval > 0 && !plugin.drops().active()) {
            dropLeft--;
            if (enoughPlayers && warnings.contains(dropLeft)) {
                plugin.msg().broadcast("drop-warning", "time", Text.time(dropLeft));
            }
            if (dropLeft <= 0) {
                dropLeft = dropInterval;
                if (enoughPlayers) {
                    String error = plugin.drops().start(null);
                    if (error != null && !error.equals("drop-already")) {
                        plugin.getLogger().warning("Supply drop automático omitido: no hay ubicación válida (events.yml).");
                    }
                }
            }
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }
}
