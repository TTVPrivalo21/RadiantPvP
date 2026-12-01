package dev.privalo.pvp.streak;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.combat.CombatManager;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.stats.StatsManager;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Fx;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Rewards;
import dev.privalo.pvp.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Kill streaks with tiered rewards, ELO exchange on kills and bounties (automatic and by command). */
public final class StreakManager implements Listener {

    /** What happened to the victim's stats (computed wherever the victim's stats live). */
    private record VictimOutcome(int lostStreak, double bounty, int eloLoss) {
    }

    private final RadiantPvP plugin;
    private final Map<String, Long> recentKills = new HashMap<>();

    public StreakManager(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    private YamlConfiguration config() {
        return plugin.streaksConfig();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        if (plugin.duels().inDuel(victim) || plugin.disabledWorld(victim.getWorld())) {
            return;
        }
        Player killer = victim.getKiller();
        if (killer == null) {
            CombatManager.Tag tag = plugin.combat().tag(victim.getUniqueId());
            if (tag != null && tag.lastAttacker() != null && plugin.combat().isTagged(victim)) {
                killer = Bukkit.getPlayer(tag.lastAttacker());
            }
        }
        if (killer != null && (killer.equals(victim) || plugin.duels().inDuel(killer))) {
            killer = null;
        }
        recordKill(killer, victim.getUniqueId(), victim.getName(), victim, victim.getLocation());
        plugin.combat().untag(victim, false);
        plugin.hud().forget(victim.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        String prefix = event.getPlayer().getUniqueId() + ">";
        recentKills.keySet().removeIf(key -> key.startsWith(prefix));
    }

    /**
     * Records a PvP kill. {@code killer} may be null (death without killer); {@code victim} is null when the
     * victim is offline (a combat-log mannequin), in which case the death was already counted on logout.
     */
    public void recordKill(Player killer, UUID victimId, String victimName, Player victim, Location location) {
        boolean farm = killer != null && isFarm(killer.getUniqueId(), victimId);
        int killerElo = killer == null ? 0 : plugin.stats().get(killer).elo();
        boolean clearBounty = killer != null || config().getBoolean("bounty.clear-on-death-without-killer", false);
        boolean countDeath = victim != null;
        StatsManager stats = plugin.stats();
        int minimumElo = stats.eloMinimum();
        boolean exchangeElo = killer != null && !farm;
        double k = plugin.getConfig().getDouble("elo.k-factor", 32);
        boolean eloEnabled = plugin.getConfig().getBoolean("elo.enabled", true);
        Player finalKiller = killer;
        // runs on the main thread for online victims, on the stats thread for offline ones
        stats.modify(victimId, victimName, victimStats -> {
            int lost = countDeath ? victimStats.addDeath(true) : victimStats.resetStreak();
            double bounty = victimStats.bounty();
            if (clearBounty) {
                victimStats.bounty(0);
            }
            int eloLoss = 0;
            int gain = 0;
            if (exchangeElo && eloEnabled) {
                gain = StatsManager.eloDelta(k, killerElo, victimStats.elo());
                int before = victimStats.elo();
                victimStats.elo(Math.max(minimumElo, before - gain));
                eloLoss = before - victimStats.elo();
            }
            VictimOutcome outcome = new VictimOutcome(lost, clearBounty ? bounty : 0, eloLoss);
            int finalGain = gain;
            if (Bukkit.isPrimaryThread()) {
                finish(finalKiller, victimId, victimName, victim, location, outcome, finalGain, farm);
            } else {
                Bukkit.getScheduler().runTask(plugin, () -> finish(finalKiller, victimId, victimName,
                        Bukkit.getPlayer(victimId), location, outcome, finalGain, farm));
            }
        });
    }

    private boolean isFarm(UUID killer, UUID victim) {
        long cooldown = Durations.millis(config().getString("anti-farm.same-victim-cooldown", "5m"), 300_000);
        if (cooldown <= 0) {
            return false;
        }
        long now = System.currentTimeMillis();
        String key = killer + ">" + victim;
        Long last = recentKills.get(key);
        if (recentKills.size() > 2000) {
            recentKills.values().removeIf(time -> now - time > cooldown);
        }
        if (last != null && now - last < cooldown) {
            return true;
        }
        recentKills.put(key, now);
        return false;
    }

    private void finish(Player killer, UUID victimId, String victimName, Player victim, Location location,
                        VictimOutcome outcome, int eloGain, boolean farm) {
        YamlConfiguration config = config();
        String killerName = killer == null ? "?" : killer.getName();
        if (killer != null && outcome.lostStreak() >= Math.max(1, config.getInt("announce-end-min", 5))) {
            plugin.msg().broadcast("streak-ended", "killer", killerName, "victim", victimName,
                    "streak", String.valueOf(outcome.lostStreak()));
        }
        if (killer != null && outcome.bounty() > 0 && config.getBoolean("bounty.enabled", true)) {
            plugin.currency().give(killer.getUniqueId(), killerName, outcome.bounty());
            plugin.msg().broadcast("bounty-claimed", "killer", killerName, "victim", victimName,
                    "amount", plugin.currency().format(outcome.bounty()));
        }
        if (victim != null && victim.isOnline() && killer != null) {
            plugin.msg().send(victim, "death-message", "killer", killerName,
                    "elo_change", StatsManager.signed(-outcome.eloLoss()));
        }
        if (killer == null || !killer.isOnline()) {
            return;
        }
        if (farm) {
            plugin.msg().send(killer, "anti-farm", "victim", victimName);
            return;
        }
        PlayerStats stats = plugin.stats().get(killer);
        int streak = stats.addKill();
        plugin.clans().recordKill(killer.getUniqueId(), victimId);
        if (eloGain != 0) {
            stats.elo(stats.elo() + eloGain);
        }
        double points = config.getDouble("per-kill.points", 1);
        if (points > 0) {
            stats.addPoints(points);
        }
        plugin.currency().giveMoney(killer, config.getDouble("per-kill.money", 0));
        plugin.msg().send(killer, "kill-message", "victim", victimName, "streak", String.valueOf(streak),
                "elo_change", StatsManager.signed(eloGain));
        ConfigurationSection tier = tierFor(streak);
        if (tier != null) {
            applyTier(killer, streak, tier);
        }
        autoBounty(killer, stats, streak);
        if (location != null) {
            Fx.dust(location.clone().add(0, 1, 0), Fx.RED, 1.5f, 20, 0.4);
        }
    }

    /** Exact tier, or the highest repeating tier whose key is below the streak and divides the distance. */
    ConfigurationSection tierFor(int streak) {
        ConfigurationSection tiers = config().getConfigurationSection("tiers");
        if (tiers == null) {
            return null;
        }
        ConfigurationSection exact = tiers.getConfigurationSection(String.valueOf(streak));
        if (exact != null) {
            return exact;
        }
        ConfigurationSection best = null;
        int bestKey = -1;
        for (String key : tiers.getKeys(false)) {
            int base;
            try {
                base = Integer.parseInt(key.trim());
            } catch (NumberFormatException ex) {
                continue;
            }
            ConfigurationSection section = tiers.getConfigurationSection(key);
            int every = section == null ? 0 : section.getInt("repeat-every", 0);
            if (every > 0 && streak > base && (streak - base) % every == 0 && base > bestKey) {
                best = section;
                bestKey = base;
            }
        }
        return best;
    }

    private void applyTier(Player killer, int streak, ConfigurationSection tier) {
        String[] kv = {"player", killer.getName(), "streak", String.valueOf(streak)};
        String broadcast = tier.getString("broadcast", "");
        if (!broadcast.isEmpty()) {
            plugin.msg().broadcastTemplate(broadcast, kv);
        }
        String title = tier.getString("title", "");
        if (!title.isEmpty()) {
            killer.showTitle(Title.title(Text.parse(Messages.apply(title, kv)), Component.empty(),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1500), Duration.ofMillis(400))));
        }
        Fx.sound(killer.getLocation(), tier.getString("sound", ""));
        Fx.burst(killer.getLocation().add(0, 1, 0), Fx.particle(tier.getString("particle", "")), 40);
        Rewards.give(plugin, killer, tier.getConfigurationSection("rewards"));
    }

    private void autoBounty(Player killer, PlayerStats stats, int streak) {
        YamlConfiguration config = config();
        if (!config.getBoolean("bounty.enabled", true) || !config.getBoolean("bounty.auto.enabled", true)) {
            return;
        }
        int start = Math.max(1, config.getInt("bounty.auto.start-at", 5));
        if (streak < start) {
            return;
        }
        double add = streak == start ? config.getDouble("bounty.auto.base", 100) : config.getDouble("bounty.auto.per-kill", 50);
        if (add <= 0) {
            return;
        }
        stats.bounty(stats.bounty() + add);
        plugin.msg().broadcast("bounty-auto", "player", killer.getName(), "amount", plugin.currency().format(stats.bounty()),
                "streak", String.valueOf(streak));
    }

    // ── /bounty ──

    /** Places a bounty paid by {@code sender}; returns false (with a message) when it cannot. */
    public boolean placeBounty(Player sender, Player target, double amount) {
        YamlConfiguration config = config();
        if (!config.getBoolean("bounty.enabled", true) || !config.getBoolean("bounty.command.enabled", true)) {
            plugin.msg().send(sender, "no-permission");
            return false;
        }
        if (sender.equals(target)) {
            plugin.msg().send(sender, "bounty-self");
            return false;
        }
        double minimum = config.getDouble("bounty.command.minimum", 10);
        if (amount < minimum) {
            plugin.msg().send(sender, "bounty-min", "amount", plugin.currency().format(minimum));
            return false;
        }
        if (!plugin.currency().take(sender, amount)) {
            plugin.msg().send(sender, "bounty-no-funds", "amount", plugin.currency().format(amount));
            return false;
        }
        PlayerStats stats = plugin.stats().get(target);
        stats.bounty(stats.bounty() + amount);
        plugin.msg().broadcast("bounty-placed", "sender", sender.getName(), "player", target.getName(),
                "amount", plugin.currency().format(amount), "total", plugin.currency().format(stats.bounty()));
        return true;
    }

    /** Online players with a bounty, highest first. */
    public List<PlayerStats> activeBounties() {
        List<PlayerStats> list = new ArrayList<>();
        for (PlayerStats stats : plugin.stats().online()) {
            if (stats.bounty() > 0) {
                list.add(stats);
            }
        }
        list.sort((a, b) -> Double.compare(b.bounty(), a.bounty()));
        return list;
    }
}
