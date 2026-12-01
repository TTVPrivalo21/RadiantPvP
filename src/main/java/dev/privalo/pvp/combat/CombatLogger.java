package dev.privalo.pvp.combat;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Punishes players who log out while tagged: instant death, a temporary mannequin that keeps their
 * inventory at stake, or only stat penalties. Pending punishments survive restarts (data/combatlog.yml).
 */
public final class CombatLogger implements Listener {

    /** A mannequin left by a player who logged out in combat. */
    private static final class Npc {
        private final UUID owner;
        private final String name;
        private final List<ItemStack> items;
        private final int droppedExp;
        private final UUID entity;
        private BukkitTask expire;

        private Npc(UUID owner, String name, List<ItemStack> items, int droppedExp, UUID entity) {
            this.owner = owner;
            this.name = name;
            this.items = items;
            this.droppedExp = droppedExp;
            this.entity = entity;
        }
    }

    private final RadiantPvP plugin;
    private final NamespacedKey key;
    private final Map<UUID, Npc> byEntity = new HashMap<>();
    private final Map<UUID, Npc> byOwner = new HashMap<>();
    private final Set<UUID> pendingPunish = new HashSet<>();
    private final Map<UUID, Integer> pendingNotice = new HashMap<>();
    private final File dataFile;

    public CombatLogger(RadiantPvP plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "combat_logger");
        this.dataFile = new File(plugin.getDataFolder(), "data/combatlog.yml");
        load();
    }

    private YamlConfiguration config() {
        return plugin.combatConfig();
    }

    private void load() {
        if (!dataFile.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
        for (String raw : yaml.getStringList("punish")) {
            try {
                pendingPunish.add(UUID.fromString(raw));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("data/combatlog.yml: UUID inválido '" + raw + "'.");
            }
        }
        var notices = yaml.getConfigurationSection("notice");
        if (notices != null) {
            for (String raw : notices.getKeys(false)) {
                try {
                    pendingNotice.put(UUID.fromString(raw), notices.getInt(raw));
                } catch (IllegalArgumentException ex) {
                    plugin.getLogger().warning("data/combatlog.yml: UUID inválido '" + raw + "'.");
                }
            }
        }
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        List<String> punish = new ArrayList<>();
        for (UUID uuid : pendingPunish) {
            punish.add(uuid.toString());
        }
        yaml.set("punish", punish);
        for (Map.Entry<UUID, Integer> entry : pendingNotice.entrySet()) {
            yaml.set("notice." + entry.getKey(), entry.getValue());
        }
        try {
            File parent = dataFile.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("no se pudo crear " + parent);
            }
            yaml.save(dataFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo guardar data/combatlog.yml: " + ex.getMessage());
        }
    }

    /** Called from PlayerQuitEvent while the player is still tagged. */
    public void handleQuit(Player player) {
        YamlConfiguration config = config();
        String mode = config.getString("logout.punishment", "NPC").toUpperCase(Locale.ROOT);
        PlayerStats stats = plugin.stats().get(player);
        int eloLoss = Math.max(0, config.getInt("logout.penalties.elo-loss", 15));
        if (config.getBoolean("logout.penalties.reset-streak", true)) {
            stats.resetStreak();
        }
        if (eloLoss > 0) {
            int before = stats.elo();
            stats.elo(Math.max(plugin.getConfig().getInt("elo.minimum", 100), before - eloLoss));
            eloLoss = before - stats.elo();
        }
        double pointsLoss = config.getDouble("logout.penalties.points-loss", 0);
        if (pointsLoss > 0) {
            stats.addPoints(-pointsLoss);
        }
        if (!mode.equals("KILL") && config.getBoolean("logout.penalties.add-death", true)) {
            stats.addDeath(true);
        }
        pendingNotice.put(player.getUniqueId(), eloLoss);
        boolean broadcast = config.getBoolean("logout.broadcast", true);
        switch (mode) {
            case "KILL" -> {
                if (broadcast) {
                    plugin.msg().broadcast("combat-log-broadcast", "player", player.getName());
                }
                player.setHealth(0);
            }
            case "NPC" -> {
                if (spawnNpc(player)) {
                    if (broadcast) {
                        plugin.msg().broadcast("combat-log-npc-broadcast", "player", player.getName(), "time",
                                Text.time(Durations.seconds(config.getString("logout.npc.lifetime", "30s"), 30)));
                    }
                } else {
                    if (broadcast) {
                        plugin.msg().broadcast("combat-log-broadcast", "player", player.getName());
                    }
                    player.setHealth(0);
                }
            }
            default -> {
                if (broadcast) {
                    plugin.msg().broadcast("combat-log-broadcast", "player", player.getName());
                }
            }
        }
        save();
    }

    private boolean spawnNpc(Player player) {
        YamlConfiguration config = config();
        EntityType type;
        try {
            type = EntityType.valueOf(config.getString("logout.npc.entity", "VILLAGER").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            type = EntityType.VILLAGER;
        }
        Class<? extends Entity> entityClass = type.getEntityClass();
        if (entityClass == null || !LivingEntity.class.isAssignableFrom(entityClass) || !type.isSpawnable()) {
            plugin.getLogger().warning("combat.yml: logout.npc.entity '" + type + "' no es una entidad viva; se usa VILLAGER.");
            entityClass = EntityType.VILLAGER.getEntityClass();
        }
        Location location = player.getLocation();
        PlayerInventory inventory = player.getInventory();
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack item : inventory.getContents()) {
            if (item != null && !item.getType().isAir()) {
                items.add(item.clone());
            }
        }
        int exp = Math.min(player.getLevel() * 7, 100);
        double health = player.getHealth();
        AttributeInstance playerMax = player.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = playerMax == null ? 20 : playerMax.getValue();
        String name = Messages.apply(config.getString("logout.npc.name", "%player%"), "player", player.getName());
        UUID owner = player.getUniqueId();
        Entity spawned;
        try {
            spawned = location.getWorld().spawn(location, entityClass, entity -> {
                LivingEntity living = (LivingEntity) entity;
                living.customName(Text.parse(name));
                living.setCustomNameVisible(true);
                living.setPersistent(false);
                living.setRemoveWhenFarAway(false);
                living.setCanPickupItems(false);
                living.setAI(false);
                if (living instanceof Mob mob) {
                    mob.setTarget(null);
                }
                AttributeInstance max = living.getAttribute(Attribute.MAX_HEALTH);
                if (max != null) {
                    max.setBaseValue(maxHealth);
                }
                living.setHealth(Math.max(0.5, Math.min(health, maxHealth)));
                EntityEquipment equipment = living.getEquipment();
                if (equipment != null) {
                    equipment.setHelmet(inventory.getHelmet(), true);
                    equipment.setChestplate(inventory.getChestplate(), true);
                    equipment.setLeggings(inventory.getLeggings(), true);
                    equipment.setBoots(inventory.getBoots(), true);
                    equipment.setItemInMainHand(inventory.getItemInMainHand(), true);
                    equipment.setItemInOffHand(inventory.getItemInOffHand(), true);
                    equipment.setHelmetDropChance(0f);
                    equipment.setChestplateDropChance(0f);
                    equipment.setLeggingsDropChance(0f);
                    equipment.setBootsDropChance(0f);
                    equipment.setItemInMainHandDropChance(0f);
                    equipment.setItemInOffHandDropChance(0f);
                }
                living.getPersistentDataContainer().set(key, PersistentDataType.STRING, owner.toString());
            });
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("No se pudo crear el maniquí de " + player.getName() + ": " + ex.getMessage());
            return false;
        }
        Npc npc = new Npc(owner, player.getName(), items, exp, spawned.getUniqueId());
        long lifetime = Durations.ticks(config.getString("logout.npc.lifetime", "30s"), 600);
        npc.expire = Bukkit.getScheduler().runTaskLater(plugin, () -> expire(npc), lifetime);
        byEntity.put(npc.entity, npc);
        byOwner.put(owner, npc);
        return true;
    }

    private void expire(Npc npc) {
        byEntity.remove(npc.entity);
        byOwner.remove(npc.owner);
        Entity entity = Bukkit.getEntity(npc.entity);
        if (entity != null) {
            entity.remove();
        }
    }

    /** Called on join: removes a living mannequin, applies a pending punishment and shows the penalty notice. */
    public void handleJoin(Player player) {
        UUID uuid = player.getUniqueId();
        Npc npc = byOwner.remove(uuid);
        boolean changed = false;
        if (npc != null) {
            byEntity.remove(npc.entity);
            if (npc.expire != null) {
                npc.expire.cancel();
            }
            Entity entity = Bukkit.getEntity(npc.entity);
            if (entity instanceof LivingEntity living && !living.isDead()) {
                player.setHealth(Math.max(0.5, Math.min(living.getHealth(), player.getHealth())));
                living.remove();
            }
        }
        if (pendingPunish.remove(uuid)) {
            player.getInventory().clear();
            player.setLevel(0);
            player.setExp(0f);
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.msg().send(player, "combat-log-punished"), 20L);
            changed = true;
        } else if (npc != null && pendingNotice.containsKey(uuid)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.msg().send(player, "combat-log-survived"), 20L);
        }
        Integer elo = pendingNotice.remove(uuid);
        if (elo != null) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.msg().send(player, "combat-log-penalty", "elo", String.valueOf(elo)), 25L);
            changed = true;
        }
        if (changed) {
            save();
        }
    }

    private Npc npcOf(Entity entity) {
        Npc npc = byEntity.get(entity.getUniqueId());
        if (npc == null && entity.getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
            // a stale mannequin from a crash: it carries no inventory any more
            entity.remove();
        }
        return npc;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onNpcDeath(EntityDeathEvent event) {
        Npc npc = byEntity.remove(event.getEntity().getUniqueId());
        if (npc == null) {
            return;
        }
        byOwner.remove(npc.owner);
        if (npc.expire != null) {
            npc.expire.cancel();
        }
        event.getDrops().clear();
        event.getDrops().addAll(npc.items);
        event.setDroppedExp(npc.droppedExp);
        pendingPunish.add(npc.owner);
        save();
        Player killer = event.getEntity().getKiller();
        Location location = event.getEntity().getLocation();
        if (killer != null) {
            plugin.msg().broadcast("combat-log-npc-killed", "killer", killer.getName(), "player", npc.name);
            plugin.streaks().recordKill(killer, npc.owner, npc.name, null, location);
        } else {
            plugin.streaks().recordKill(null, npc.owner, npc.name, null, location);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (npcOf(event.getRightClicked()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTransform(EntityTransformEvent event) {
        if (npcOf(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) {
        if (event.getClass() == EntityCombustEvent.class && npcOf(event.getEntity()) != null) {
            event.setCancelled(true);
        }
    }

    /** Removes every mannequin (owners keep their items) and stores pending punishments. */
    public void shutdown() {
        for (Npc npc : new ArrayList<>(byEntity.values())) {
            if (npc.expire != null) {
                npc.expire.cancel();
            }
            Entity entity = Bukkit.getEntity(npc.entity);
            if (entity != null) {
                entity.remove();
            }
        }
        byEntity.clear();
        byOwner.clear();
        save();
    }
}
