package dev.privalo.pvp.combat;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Fx;
import dev.privalo.pvp.util.Text;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectTypeCategory;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Detects PvP damage of every kind, tags both sides, enforces restrictions and safe zones. */
public final class CombatListener implements Listener {

    private static final Set<String> PEARL_CAUSES = Set.of("ENDER_PEARL", "CHORUS_FRUIT", "CONSUMABLE_EFFECT");

    private final RadiantPvP plugin;
    private final Set<UUID> kicked = new HashSet<>();
    private final Map<UUID, Long> notices = new HashMap<>();

    public CombatListener(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    private YamlConfiguration config() {
        return plugin.combatConfig();
    }

    /** The player responsible for this damage, honouring the tag-on toggles; null when not PvP. */
    private Player attacker(EntityDamageByEntityEvent event) {
        YamlConfiguration config = config();
        Entity damager = event.getDamager();
        if (damager instanceof Player player) {
            return config.getBoolean("tag-on.melee", true) ? player : null;
        }
        if (damager instanceof ThrownPotion potion) {
            return config.getBoolean("tag-on.potions", true) && potion.getShooter() instanceof Player p ? p : null;
        }
        if (damager instanceof Projectile projectile) {
            ProjectileSource shooter = projectile.getShooter();
            return config.getBoolean("tag-on.projectiles", true) && shooter instanceof Player p ? p : null;
        }
        if (damager instanceof AreaEffectCloud cloud) {
            return config.getBoolean("tag-on.potions", true) && cloud.getSource() instanceof Player p ? p : null;
        }
        boolean explosion = damager instanceof TNTPrimed || damager instanceof EnderCrystal
                || event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.BLOCK_EXPLOSION;
        if (explosion && !config.getBoolean("tag-on.explosions", true)) {
            return null;
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) {
            return p;
        }
        Entity causing = event.getDamageSource().getCausingEntity();
        return causing instanceof Player p ? p : null;
    }

    private boolean pvpBlockedBySafezone(Player attacker, Player victim) {
        Safezones safezones = plugin.safezones();
        return safezones.enabled() && config().getBoolean("safezones.disable-pvp", true)
                && (safezones.isSafe(victim.getLocation()) || safezones.isSafe(attacker.getLocation()));
    }

    /** The player behind any damage (melee, projectile, potion cloud, TNT, crystal), ignoring the tag-on toggles. */
    private static Player responsible(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            return player;
        }
        if (damager instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player player) {
            return player;
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player player) {
            return player;
        }
        return event.getDamageSource().getCausingEntity() instanceof Player player ? player : null;
    }

    /** Safe zones and clan friendly fire; duels are left to the duel manager. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onProtectedDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = responsible(event);
        if (attacker == null || attacker.equals(victim) || plugin.duels().inDuel(victim)) {
            return;
        }
        if (pvpBlockedBySafezone(attacker, victim)) {
            event.setCancelled(true);
            if (notice(attacker.getUniqueId())) {
                plugin.msg().sendBar(attacker, "combat-safezone-pvp");
            }
            return;
        }
        if (plugin.clans().protects(attacker, victim)) {
            event.setCancelled(true);
            if (notice(attacker.getUniqueId())) {
                plugin.clans().msg().sendBar(attacker, "friendly-fire-blocked");
            }
        }
    }

    private boolean blocked(Player attacker, Player victim) {
        return pvpBlockedBySafezone(attacker, victim) || plugin.clans().protects(attacker, victim);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = attacker(event);
        if (attacker == null || attacker.equals(victim)) {
            return;
        }
        plugin.hud().recordHit(attacker, victim, event.getFinalDamage());
        if (plugin.duels().inDuel(victim) || plugin.duels().inDuel(attacker)) {
            return;
        }
        plugin.combat().tag(victim, attacker);
        plugin.combat().tag(attacker, victim);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        if (!(event.getPotion().getShooter() instanceof Player shooter) || !harmful(event.getPotion().getEffects())) {
            return;
        }
        for (LivingEntity entity : new ArrayList<>(event.getAffectedEntities())) {
            if (!(entity instanceof Player victim) || victim.equals(shooter) || plugin.duels().inDuel(victim)) {
                continue;
            }
            if (blocked(shooter, victim)) {
                event.setIntensity(victim, 0);
                continue;
            }
            if (config().getBoolean("tag-on.potions", true) && event.getIntensity(victim) > 0) {
                plugin.combat().tag(victim, shooter);
                plugin.combat().tag(shooter, victim);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent event) {
        AreaEffectCloud cloud = event.getEntity();
        if (!(cloud.getSource() instanceof Player shooter)) {
            return;
        }
        List<PotionEffect> effects = new ArrayList<>(cloud.getCustomEffects());
        if (cloud.getBasePotionType() != null) {
            effects.addAll(cloud.getBasePotionType().getPotionEffects());
        }
        if (!harmful(effects)) {
            return;
        }
        event.getAffectedEntities().removeIf(entity -> entity instanceof Player victim && !victim.equals(shooter)
                && !plugin.duels().inDuel(victim) && blocked(shooter, victim));
        if (!config().getBoolean("tag-on.potions", true)) {
            return;
        }
        for (LivingEntity entity : event.getAffectedEntities()) {
            if (entity instanceof Player victim && !victim.equals(shooter) && !plugin.duels().inDuel(victim)) {
                plugin.combat().tag(victim, shooter);
                plugin.combat().tag(shooter, victim);
            }
        }
    }

    private static boolean harmful(Collection<PotionEffect> effects) {
        for (PotionEffect effect : effects) {
            if (effect.getType().getCategory() == PotionEffectTypeCategory.HARMFUL) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!plugin.combat().isTagged(player)) {
            return;
        }
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        String bare = colon >= 0 ? label.substring(colon + 1) : label;
        for (String blocked : config().getStringList("blocked-commands")) {
            String entry = blocked.toLowerCase(Locale.ROOT).replace("/", "").trim();
            if (entry.equals(bare) || entry.equals(label)) {
                event.setCancelled(true);
                plugin.msg().send(player, "combat-command-blocked", "command", Text.escape(bare),
                        "time", Text.time(plugin.combat().remaining(player.getUniqueId())));
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlight(PlayerToggleFlightEvent event) {
        if (event.isFlying() && config().getBoolean("restrictions.disable-flight", true) && plugin.combat().isTagged(event.getPlayer())) {
            event.setCancelled(true);
            plugin.msg().send(event.getPlayer(), "combat-no-flight");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        if (event.isGliding() && event.getEntity() instanceof Player player
                && config().getBoolean("restrictions.disable-elytra", true) && plugin.combat().isTagged(player)) {
            event.setCancelled(true);
            if (notice(player.getUniqueId())) {
                plugin.msg().send(player, "combat-no-elytra");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        Player player = event.getPlayer();
        Safezones safezones = plugin.safezones();
        if (!safezones.enabled() || !plugin.combat().isTagged(player) || !safezones.isSafe(to) || safezones.isSafe(from)) {
            return;
        }
        event.setCancelled(true);
        bounce(player, from, to);
    }

    /** Soft push away from the zone with red particles at the border. */
    private void bounce(Player player, Location from, Location to) {
        Vector direction = from.toVector().subtract(to.toVector()).setY(0);
        if (direction.lengthSquared() < 1.0E-4) {
            Safezones.Zone zone = plugin.safezones().zoneAt(to);
            direction = zone == null ? player.getLocation().getDirection().multiply(-1).setY(0)
                    : from.toVector().subtract(zone.center(from).toVector()).setY(0);
        }
        if (direction.lengthSquared() < 1.0E-4) {
            direction = new Vector(1, 0, 0);
        }
        double strength = config().getDouble("safezones.push-strength", 0.9);
        player.setVelocity(direction.normalize().multiply(strength).setY(0.3));
        if (config().getBoolean("safezones.particles", true)) {
            Fx.dust(to.clone().add(0, 1, 0), Fx.RED, 1.6f, 25, 0.5);
        }
        if (player.isGliding()) {
            player.setGliding(false);
        }
        if (notice(player.getUniqueId())) {
            plugin.msg().sendBar(player, "combat-safezone-blocked");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!PEARL_CAUSES.contains(event.getCause().name()) || !config().getBoolean("restrictions.block-teleport-into-safezone", true)) {
            return;
        }
        Player player = event.getPlayer();
        Safezones safezones = plugin.safezones();
        if (plugin.combat().isTagged(player) && safezones.isSafe(event.getTo()) && !safezones.isSafe(event.getFrom())) {
            event.setCancelled(true);
            plugin.msg().send(player, "combat-safezone-blocked");
        }
    }

    private boolean notice(UUID uuid) {
        long now = System.currentTimeMillis();
        Long last = notices.get(uuid);
        if (last != null && now - last < 1500) {
            return false;
        }
        notices.put(uuid, now);
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKick(PlayerKickEvent event) {
        if (!event.isCancelled()) {
            kicked.add(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        boolean wasKicked = kicked.remove(player.getUniqueId());
        notices.remove(player.getUniqueId());
        plugin.safezones().forget(player.getUniqueId());
        if (plugin.combat().isTagged(player) && (!wasKicked || config().getBoolean("logout.punish-on-kick", false))) {
            plugin.combatLogger().handleQuit(player);
        }
        plugin.combat().untag(player, false);
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onJoin(PlayerJoinEvent event) {
        plugin.combatLogger().handleJoin(event.getPlayer());
    }
}
