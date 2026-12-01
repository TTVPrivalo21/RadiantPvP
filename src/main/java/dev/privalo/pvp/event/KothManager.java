package dev.privalo.pvp.event;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Fx;
import dev.privalo.pvp.util.Locs;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Rewards;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** King of the Hill: hold the zone alone for the capture time; leaving or taking damage interrupts. */
public final class KothManager implements Listener {

    /** A hill from events.yml. */
    public record Hill(String name, Location center, double radius, long captureSeconds) {
    }

    private final RadiantPvP plugin;
    private final Map<String, Hill> hills = new LinkedHashMap<>();
    private final EventBar bar = new EventBar();
    private Hill active;
    private UUID capper;
    private int progress;
    private long startedAt;
    private BukkitTask task;

    public KothManager(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    private YamlConfiguration config() {
        return plugin.eventsConfig();
    }

    public void reload() {
        hills.clear();
        ConfigurationSection section = config().getConfigurationSection("koth.hills");
        if (section == null) {
            return;
        }
        long defaultCapture = Durations.seconds(config().getString("koth.capture-time", "60s"), 60);
        for (String name : section.getKeys(false)) {
            Location center = Locs.parse(section.getString(name + ".center"));
            if (center == null) {
                plugin.getLogger().warning("events.yml: colina '" + name + "' sin centro válido o mundo no cargado.");
                continue;
            }
            double radius = Math.max(1, section.getDouble(name + ".radius", 5));
            long capture = Math.max(1, Durations.seconds(section.getString(name + ".capture-time"), defaultCapture));
            hills.put(name.toLowerCase(Locale.ROOT), new Hill(name, center, radius, capture));
        }
    }

    public boolean active() {
        return active != null;
    }

    public String activeName() {
        return active == null ? "-" : active.name();
    }

    public List<String> names() {
        List<String> names = new ArrayList<>();
        for (Hill hill : hills.values()) {
            names.add(hill.name());
        }
        return names;
    }

    public boolean exists(String name) {
        return hills.containsKey(name.toLowerCase(Locale.ROOT));
    }

    public void create(String name, Location center, double radius) {
        String path = "koth.hills." + name;
        config().set(path + ".center", Locs.serializeBlock(center));
        config().set(path + ".radius", radius);
        plugin.saveEventsConfig();
        reload();
    }

    public boolean delete(String name) {
        Hill hill = hills.get(name.toLowerCase(Locale.ROOT));
        if (hill == null) {
            return false;
        }
        if (active != null && active.name().equalsIgnoreCase(hill.name())) {
            stop(false);
        }
        config().set("koth.hills." + hill.name(), null);
        plugin.saveEventsConfig();
        reload();
        return true;
    }

    /** Starts a hill (random when name is null). Returns a message key on failure, null on success. */
    public String start(String name) {
        if (active != null) {
            return "koth-already";
        }
        if (hills.isEmpty()) {
            return "koth-no-hills";
        }
        Hill hill;
        if (name == null) {
            List<Hill> list = new ArrayList<>(hills.values());
            hill = list.get(ThreadLocalRandom.current().nextInt(list.size()));
        } else {
            hill = hills.get(name.toLowerCase(Locale.ROOT));
            if (hill == null) {
                return "koth-unknown";
            }
        }
        active = hill;
        capper = null;
        progress = 0;
        startedAt = System.currentTimeMillis();
        plugin.msg().broadcast("koth-start", "hill", hill.name(), "location", Locs.pretty(hill.center()),
                "time", Text.time(hill.captureSeconds()));
        for (Player player : Bukkit.getOnlinePlayers()) {
            Fx.sound(player, "event.raid.horn:0.7:1.2");
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 0L, 20L);
        return null;
    }

    public void stop(boolean announce) {
        if (active == null) {
            return;
        }
        if (announce) {
            plugin.msg().broadcast("koth-ended", "hill", active.name());
        }
        cleanup();
    }

    private void cleanup() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        bar.hide();
        active = null;
        capper = null;
        progress = 0;
    }

    private boolean inZone(Player player) {
        Location location = player.getLocation();
        Location center = active.center();
        if (!location.getWorld().equals(center.getWorld()) || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                || plugin.duels().inDuel(player)) {
            return false;
        }
        double dx = location.getX() - (center.getBlockX() + 0.5);
        double dz = location.getZ() - (center.getBlockZ() + 0.5);
        double height = config().getDouble("koth.height", 4);
        return dx * dx + dz * dz <= active.radius() * active.radius() && Math.abs(location.getY() - center.getY()) <= height;
    }

    private void tick() {
        if (active == null) {
            return;
        }
        long max = Durations.millis(config().getString("koth.max-duration", "15m"), 900_000);
        if (max > 0 && System.currentTimeMillis() - startedAt > max) {
            stop(true);
            return;
        }
        List<Player> inside = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (inZone(player)) {
                inside.add(player);
            }
        }
        Fx.ring(active.center().clone().add(0.5, 0, 0.5), active.radius(), (int) Math.min(80, 8 * active.radius()));
        String status;
        if (inside.isEmpty()) {
            if (capper != null) {
                interrupt(Bukkit.getPlayer(capper), "reason-left");
            }
            status = config().getString("koth.status-idle", "");
        } else if (inside.size() == 1) {
            Player player = inside.get(0);
            if (!player.getUniqueId().equals(capper)) {
                if (capper != null) {
                    interrupt(Bukkit.getPlayer(capper), "reason-left");
                }
                capper = player.getUniqueId();
                progress = 0;
                plugin.msg().broadcast("koth-capturing", "player", player.getName(), "hill", active.name());
            }
            progress++;
            Fx.sound(player, "block.note_block.bit:0.5:" + (0.8 + Math.min(1.2, progress / (double) active.captureSeconds())));
            if (progress >= active.captureSeconds()) {
                win(player);
                return;
            }
            status = Messages.apply(config().getString("koth.status-capturing", ""), "player", player.getName(),
                    "progress", String.valueOf(progress), "capture", String.valueOf(active.captureSeconds()));
        } else {
            status = Messages.apply(config().getString("koth.status-contested", ""), "count", String.valueOf(inside.size()));
        }
        status = Messages.apply(status, "location", Locs.pretty(active.center()));
        String text = Messages.apply(config().getString("koth.bossbar-text", ""), "hill", active.name(), "status", status);
        boolean worldOnly = config().getString("koth.bossbar-scope", "all").equalsIgnoreCase("world");
        bar.update(text, capper == null ? 1f : progress / (float) active.captureSeconds(), worldOnly ? active.center().getWorld() : null);
    }

    /** Capture interrupted; progress is reset when the matching reset-on-* option is on. */
    private void interrupt(Player player, String reasonKey) {
        boolean damage = reasonKey.equals("reason-damage");
        if (!config().getBoolean(damage ? "koth.reset-on-damage" : "koth.reset-on-leave", true)) {
            // progress is kept (paused) until the capper comes back or someone else takes over
            return;
        }
        if (player != null && progress > 0) {
            plugin.msg().send(player, "koth-interrupted", "reason", plugin.msg().raw(reasonKey));
            Fx.sound(player, "block.note_block.bass:1:0.6");
        }
        progress = 0;
        if (!damage) {
            capper = null;
        }
    }

    private void win(Player player) {
        Hill hill = active;
        plugin.msg().broadcast("koth-won", "player", player.getName(), "hill", hill.name());
        Fx.burst(player.getLocation().add(0, 1, 0), org.bukkit.Particle.TOTEM_OF_UNDYING, 60);
        for (Player online : Bukkit.getOnlinePlayers()) {
            Fx.sound(online, "ui.toast.challenge_complete:0.8:1");
        }
        Rewards.give(plugin, player, config().getConfigurationSection("koth.rewards"));
        cleanup();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (active != null && capper != null && event.getEntity() instanceof Player player
                && player.getUniqueId().equals(capper) && event.getFinalDamage() > 0) {
            interrupt(player, "reason-damage");
        }
    }

    public void shutdown() {
        cleanup();
    }
}
