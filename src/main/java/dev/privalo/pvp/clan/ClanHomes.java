package dev.privalo.pvp.clan;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Fx;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Clan home teleports with a warmup that is cancelled by moving, taking damage or entering combat. */
public final class ClanHomes implements Listener {

    private static final class Warmup {
        private final Location destination;
        private BukkitTask task;
        private long secondsLeft;

        private Warmup(Location destination, long seconds) {
            this.destination = destination;
            this.secondsLeft = seconds;
        }
    }

    private final RadiantPvP plugin;
    private final Map<UUID, Warmup> warmups = new HashMap<>();

    public ClanHomes(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    public boolean warming(Player player) {
        return warmups.containsKey(player.getUniqueId());
    }

    /** Starts the warmup (checks were done by the caller). */
    public void start(Player player, Location destination) {
        cancel(player, null);
        long seconds = Math.max(0, Durations.seconds(plugin.clansConfig().getString("home.warmup", "5s"), 5));
        if (seconds == 0) {
            teleport(player, destination);
            return;
        }
        Warmup warmup = new Warmup(destination, seconds);
        warmups.put(player.getUniqueId(), warmup);
        plugin.clans().msg().send(player, "home-warmup", "time", Text.time(seconds));
        warmup.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(player, warmup), 20L, 20L);
    }

    private void tick(Player player, Warmup warmup) {
        if (!player.isOnline() || warmups.get(player.getUniqueId()) != warmup) {
            warmup.task.cancel();
            return;
        }
        if (plugin.combat().isTagged(player) || plugin.duels().inDuel(player)) {
            cancel(player, "home-cancelled-combat");
            return;
        }
        warmup.secondsLeft--;
        if (warmup.secondsLeft <= 0) {
            warmup.task.cancel();
            warmups.remove(player.getUniqueId());
            teleport(player, warmup.destination);
            return;
        }
        plugin.clans().msg().sendBar(player, "home-countdown", "time", Text.time(warmup.secondsLeft));
        Fx.dust(player.getLocation().add(0, 1, 0), Fx.RED_LIGHT, 1.2f, 12, 0.4);
    }

    private void teleport(Player player, Location destination) {
        player.teleportAsync(destination).thenAccept(success -> {
            if (success) {
                plugin.clans().msg().send(player, "home-teleported");
                Fx.sound(player, "entity.enderman.teleport:0.8:1.2");
            }
        });
    }

    /** Cancels a running warmup, with a message key (null = silent). */
    public void cancel(Player player, String messageKey) {
        Warmup warmup = warmups.remove(player.getUniqueId());
        if (warmup == null) {
            return;
        }
        if (warmup.task != null) {
            warmup.task.cancel();
        }
        if (messageKey != null) {
            plugin.clans().msg().send(player, messageKey);
            Fx.sound(player, "block.note_block.bass:1:0.6");
        }
    }

    public void shutdown() {
        for (Warmup warmup : warmups.values()) {
            if (warmup.task != null) {
                warmup.task.cancel();
            }
        }
        warmups.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!warming(event.getPlayer()) || !plugin.clansConfig().getBoolean("home.cancel-on-move", true)) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() != to.getBlockX() || from.getBlockY() != to.getBlockY() || from.getBlockZ() != to.getBlockZ()) {
            cancel(event.getPlayer(), "home-cancelled-move");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && warming(player)
                && plugin.clansConfig().getBoolean("home.cancel-on-damage", true)) {
            cancel(player, "home-cancelled-damage");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        cancel(event.getPlayer(), null);
    }
}
