package dev.privalo.pvp.combat;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Fx;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Combat tags: timers, red BossBar, flight/elytra restrictions and last-attacker tracking. */
public final class CombatManager {

    /** One player's tag. */
    public static final class Tag {
        private long expiresAt;
        private UUID lastAttacker;
        private String lastAttackerName = "?";
        private BossBar bar;
        private boolean hadAllowFlight;

        public UUID lastAttacker() {
            return lastAttacker;
        }

        public String lastAttackerName() {
            return lastAttackerName;
        }
    }

    private final RadiantPvP plugin;
    private final Map<UUID, Tag> tags = new HashMap<>();
    private BukkitTask task;
    private long durationMillis = 15_000;

    public CombatManager(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        durationMillis = Math.max(1000, Durations.millis(config().getString("duration", "15s"), 15_000));
        if (task != null) {
            task.cancel();
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    private YamlConfiguration config() {
        return plugin.combatConfig();
    }

    public long durationMillis() {
        return durationMillis;
    }

    /** Tags (or refreshes) a player who fought against {@code opponent}. */
    public void tag(Player player, Player opponent) {
        if (player.hasPermission("radiantpvp.combat.bypass") || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR || plugin.disabledWorld(player.getWorld())) {
            return;
        }
        Tag tag = tags.get(player.getUniqueId());
        boolean fresh = tag == null;
        if (fresh) {
            tag = new Tag();
            tags.put(player.getUniqueId(), tag);
        }
        tag.expiresAt = System.currentTimeMillis() + durationMillis;
        if (opponent != null) {
            tag.lastAttacker = opponent.getUniqueId();
            tag.lastAttackerName = opponent.getName();
        }
        if (fresh) {
            onTagged(player, tag);
        }
    }

    private void onTagged(Player player, Tag tag) {
        plugin.msg().send(player, "combat-tagged", "time", Text.time(durationMillis / 1000));
        Fx.sound(player, config().getString("display.tag-sound", ""));
        YamlConfiguration config = config();
        if (config.getBoolean("restrictions.disable-flight", true) && player.getGameMode() != GameMode.CREATIVE) {
            tag.hadAllowFlight = player.getAllowFlight();
            if (player.isFlying()) {
                player.setFlying(false);
                plugin.msg().send(player, "combat-no-flight");
            }
            player.setAllowFlight(false);
        }
        if (config.getBoolean("restrictions.disable-elytra", true) && player.isGliding()) {
            player.setGliding(false);
            plugin.msg().send(player, "combat-no-elytra");
        }
        if (config.getBoolean("display.bossbar", true)) {
            tag.bar = BossBar.bossBar(Text.parse(barText(tag)), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
            player.showBossBar(tag.bar);
        }
    }

    public boolean isTagged(Player player) {
        return isTagged(player.getUniqueId());
    }

    public boolean isTagged(UUID uuid) {
        Tag tag = tags.get(uuid);
        return tag != null && tag.expiresAt > System.currentTimeMillis();
    }

    public Tag tag(UUID uuid) {
        return tags.get(uuid);
    }

    /** Seconds left (rounded up), 0 when not tagged. */
    public long remaining(UUID uuid) {
        Tag tag = tags.get(uuid);
        if (tag == null) {
            return 0;
        }
        long millis = tag.expiresAt - System.currentTimeMillis();
        return millis <= 0 ? 0 : (millis + 999) / 1000;
    }

    /** Removes the tag (death, duel start, logout...). */
    public void untag(Player player, boolean notify) {
        Tag tag = tags.remove(player.getUniqueId());
        if (tag == null) {
            return;
        }
        if (tag.bar != null) {
            player.hideBossBar(tag.bar);
        }
        if (tag.hadAllowFlight && player.isOnline() && !player.getAllowFlight()) {
            player.setAllowFlight(true);
        }
        if (notify && player.isOnline()) {
            plugin.msg().send(player, "combat-untagged");
            Fx.sound(player, config().getString("display.untag-sound", ""));
        }
    }

    /** Forgets a player without touching the (already gone) player object. */
    public void forget(UUID uuid) {
        tags.remove(uuid);
    }

    private String barText(Tag tag) {
        long seconds = Math.max(0, (tag.expiresAt - System.currentTimeMillis() + 999) / 1000);
        return Messages.apply(config().getString("display.bossbar-text", ""), "time", Text.time(seconds),
                "opponent", Text.escape(tag.lastAttackerName));
    }

    /** ActionBar text for a tagged player, or null when the actionbar display is off. */
    public String actionBar(Player player) {
        Tag tag = tags.get(player.getUniqueId());
        if (tag == null || !config().getBoolean("display.actionbar", true)) {
            return null;
        }
        return Messages.apply(config().getString("display.actionbar-text", ""), "time", Text.time(remaining(player.getUniqueId())),
                "opponent", Text.escape(tag.lastAttackerName));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Tag>> iterator = tags.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Tag> entry = iterator.next();
            Player player = Bukkit.getPlayer(entry.getKey());
            Tag tag = entry.getValue();
            if (player == null) {
                iterator.remove();
                continue;
            }
            if (tag.expiresAt <= now) {
                iterator.remove();
                if (tag.bar != null) {
                    player.hideBossBar(tag.bar);
                }
                if (tag.hadAllowFlight && !player.getAllowFlight()) {
                    player.setAllowFlight(true);
                }
                plugin.msg().send(player, "combat-untagged");
                Fx.sound(player, config().getString("display.untag-sound", ""));
                continue;
            }
            if (tag.bar != null) {
                float progress = Math.max(0f, Math.min(1f, (tag.expiresAt - now) / (float) durationMillis));
                tag.bar.progress(progress);
                tag.bar.name(Text.parse(barText(tag)));
            }
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Map.Entry<UUID, Tag> entry : tags.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                if (entry.getValue().bar != null) {
                    player.hideBossBar(entry.getValue().bar);
                }
                if (entry.getValue().hadAllowFlight) {
                    player.setAllowFlight(true);
                }
            }
        }
        tags.clear();
    }
}
