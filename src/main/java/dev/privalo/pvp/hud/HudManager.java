package dev.privalo.pvp.hud;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Non-intrusive ActionBar HUD: damage dealt, opponent health bar and combo after each hit;
 * otherwise the combat-tag timer while tagged. Nothing is sent to players who are not fighting.
 */
public final class HudManager {

    /** Last hit dealt by a player. */
    private static final class Hit {
        private UUID target;
        private String targetName = "";
        private double damage;
        private long time;
        private int combo;
    }

    private final RadiantPvP plugin;
    private final Map<UUID, Hit> hits = new HashMap<>();
    private BukkitTask task;
    private long displayMillis = 3000;
    private long comboMillis = 2500;

    public HudManager(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        FileConfiguration config = plugin.getConfig();
        displayMillis = Durations.millis(config.getString("hud.display-time", "3s"), 3000);
        comboMillis = Durations.millis(config.getString("hud.combo-timeout", "2.5s"), 2500);
        if (task != null) {
            task.cancel();
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::render, 4L, 4L);
    }

    public void recordHit(Player attacker, Player victim, double damage) {
        long now = System.currentTimeMillis();
        Hit hit = hits.computeIfAbsent(attacker.getUniqueId(), k -> new Hit());
        boolean sameTarget = victim.getUniqueId().equals(hit.target) && now - hit.time <= comboMillis;
        hit.combo = sameTarget ? hit.combo + 1 : 1;
        hit.target = victim.getUniqueId();
        hit.targetName = victim.getName();
        hit.damage = damage;
        hit.time = now;
        Hit victimHit = hits.get(victim.getUniqueId());
        if (victimHit != null) {
            // being hit breaks your own combo
            victimHit.combo = 0;
        }
    }

    /** Current combo of a player (0 when expired). */
    public int combo(UUID uuid) {
        Hit hit = hits.get(uuid);
        return hit == null || System.currentTimeMillis() - hit.time > comboMillis ? 0 : hit.combo;
    }

    public void forget(UUID uuid) {
        hits.remove(uuid);
    }

    /** Flips the HUD for a player; returns the new state. */
    public boolean toggle(Player player) {
        PlayerStats stats = plugin.stats().get(player);
        stats.hud(!stats.hud());
        if (!stats.hud()) {
            player.sendActionBar(Text.parse(""));
        }
        return stats.hud();
    }

    private void render() {
        long now = System.currentTimeMillis();
        hits.values().removeIf(hit -> now - hit.time > Math.max(displayMillis, comboMillis) + 5000);
        for (Player player : Bukkit.getOnlinePlayers()) {
            Hit hit = hits.get(player.getUniqueId());
            boolean tagged = plugin.combat().isTagged(player);
            if (hit == null && !tagged) {
                continue;
            }
            if (!plugin.stats().get(player).hud()) {
                continue;
            }
            String text = null;
            if (hit != null && now - hit.time <= displayMillis) {
                text = hitText(hit);
            } else if (tagged) {
                text = plugin.combat().actionBar(player);
            }
            if (text != null && !text.isEmpty()) {
                player.sendActionBar(Text.parse(text));
            }
        }
    }

    private String hitText(Hit hit) {
        FileConfiguration config = plugin.getConfig();
        Player target = Bukkit.getPlayer(hit.target);
        double health = target == null ? 0 : target.getHealth() + target.getAbsorptionAmount();
        double max = 20;
        if (target != null) {
            AttributeInstance attribute = target.getAttribute(Attribute.MAX_HEALTH);
            max = attribute == null ? 20 : attribute.getValue();
        }
        int length = Math.max(1, Math.min(40, config.getInt("hud.bar-length", 10)));
        int filled = (int) Math.round(Math.max(0, Math.min(1, (target == null ? 0 : target.getHealth()) / max)) * length);
        String symbol = config.getString("hud.bar-char", "▌");
        StringBuilder bar = new StringBuilder(config.getString("hud.bar-full", "<#EF4444>"));
        bar.append(symbol.repeat(filled)).append(config.getString("hud.bar-empty", "<dark_gray>")).append(symbol.repeat(length - filled));
        bar.append("<reset>");
        return Messages.apply(config.getString("hud.hit", ""), "damage", Text.number(hit.damage), "target", Text.escape(hit.targetName),
                "health", Text.number(health), "max_health", Text.number(max), "combo", String.valueOf(Math.max(1, hit.combo)),
                "bar", bar.toString());
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        hits.clear();
    }
}
