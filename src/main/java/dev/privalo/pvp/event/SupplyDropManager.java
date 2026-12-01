package dev.privalo.pvp.event;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Durations;
import dev.privalo.pvp.util.Fx;
import dev.privalo.pvp.util.ItemParser;
import dev.privalo.pvp.util.Locs;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Rewards;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Supply drop: announced location, falling countdown, a locked chest that opens after standing next to it. */
public final class SupplyDropManager implements Listener {

    private enum State { NONE, INCOMING, LANDED, OPEN }

    private final RadiantPvP plugin;
    private final EventBar bar = new EventBar();
    private State state = State.NONE;
    private Location target;
    private Block chest;
    private long phaseEnd;
    private long landedAt;
    private UUID opener;
    private int progress;
    private BukkitTask task;

    public SupplyDropManager(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    private YamlConfiguration config() {
        return plugin.eventsConfig();
    }

    public boolean active() {
        return state != State.NONE;
    }

    public int locationCount() {
        return config().getStringList("supply-drop.locations").size();
    }

    public int addLocation(Location location) {
        List<String> list = new ArrayList<>(config().getStringList("supply-drop.locations"));
        list.add(Locs.serializeBlock(location));
        config().set("supply-drop.locations", list);
        plugin.saveEventsConfig();
        return list.size();
    }

    public void clearLocations() {
        config().set("supply-drop.locations", new ArrayList<String>());
        plugin.saveEventsConfig();
    }

    /** Picks a configured location, or a random surface spot inside random-area; null when none is possible. */
    private Location pickLocation() {
        List<Location> fixed = new ArrayList<>();
        for (String raw : config().getStringList("supply-drop.locations")) {
            Location location = Locs.parse(raw);
            if (location != null) {
                fixed.add(location.toBlockLocation());
            }
        }
        if (!fixed.isEmpty()) {
            Collections.shuffle(fixed);
            return fixed.get(0);
        }
        if (!config().getBoolean("supply-drop.random-area.enabled", true)) {
            return null;
        }
        World world = Bukkit.getWorld(config().getString("supply-drop.random-area.world", "world"));
        if (world == null) {
            return null;
        }
        int radius = Math.max(1, config().getInt("supply-drop.random-area.radius", 500));
        int cx = config().getInt("supply-drop.random-area.center-x", 0);
        int cz = config().getInt("supply-drop.random-area.center-z", 0);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 10; attempt++) {
            int x = cx + random.nextInt(-radius, radius + 1);
            int z = cz + random.nextInt(-radius, radius + 1);
            Block ground = world.getHighestBlockAt(x, z);
            if (ground.isLiquid()) {
                continue;
            }
            return ground.getLocation().add(0, 1, 0);
        }
        return null;
    }

    /** Starts a drop (at {@code forced} when given). Returns a message key on failure, null on success. */
    public String start(Location forced) {
        if (state != State.NONE) {
            return "drop-already";
        }
        Location location = forced != null ? forced.toBlockLocation() : pickLocation();
        if (location == null) {
            return "drop-no-location";
        }
        target = location;
        state = State.INCOMING;
        long fall = Durations.millis(config().getString("supply-drop.fall-delay", "30s"), 30_000);
        phaseEnd = System.currentTimeMillis() + fall;
        plugin.msg().broadcast("drop-incoming", "location", Locs.pretty(target), "time", Text.time(fall / 1000));
        for (Player player : Bukkit.getOnlinePlayers()) {
            Fx.sound(player, "item.trident.thunder:0.6:1.4");
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 0L, 20L);
        return null;
    }

    public void stop(boolean announce) {
        if (state == State.NONE) {
            return;
        }
        if (announce) {
            plugin.msg().broadcast("drop-expired");
        }
        cleanup();
    }

    private void cleanup() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        bar.hide();
        if (chest != null && chest.getType() == Material.CHEST) {
            if (chest.getState() instanceof Chest state) {
                state.getBlockInventory().clear();
            }
            chest.setType(Material.AIR);
        }
        chest = null;
        target = null;
        opener = null;
        progress = 0;
        state = State.NONE;
    }

    private void tick() {
        long now = System.currentTimeMillis();
        boolean worldOnly = config().getString("supply-drop.bossbar-scope", "all").equalsIgnoreCase("world");
        World scope = worldOnly ? target.getWorld() : null;
        String location = Locs.pretty(target);
        if (state == State.INCOMING) {
            long fall = Math.max(1, Durations.millis(config().getString("supply-drop.fall-delay", "30s"), 30_000));
            long left = phaseEnd - now;
            Fx.beam(target, 40);
            if (left <= 0) {
                land();
                return;
            }
            bar.update(Messages.apply(config().getString("supply-drop.bossbar-incoming", ""), "time", Text.time((left + 999) / 1000),
                    "location", location), left / (float) fall, scope);
            return;
        }
        long despawn = Durations.millis(config().getString("supply-drop.despawn-after", "5m"), 300_000);
        long remaining = landedAt + despawn - now;
        if (remaining <= 0 || chest == null || chest.getType() != Material.CHEST) {
            stop(true);
            return;
        }
        String status;
        float progressBar;
        if (state == State.LANDED) {
            Fx.beam(target, 25);
            long unlock = Math.max(1, Durations.seconds(config().getString("supply-drop.unlock-time", "10s"), 10));
            List<Player> near = nearby();
            Player current = opener == null ? null : Bukkit.getPlayer(opener);
            if (near.size() == 1) {
                Player player = near.get(0);
                if (!player.getUniqueId().equals(opener)) {
                    opener = player.getUniqueId();
                    progress = 0;
                }
                progress++;
                Fx.sound(player, "block.chest.locked:0.4:" + (0.8 + Math.min(1.0, progress / (double) unlock)));
                if (progress >= unlock) {
                    unlock(player);
                    return;
                }
            } else if (near.isEmpty() && current != null) {
                interrupt(current, "reason-left");
            }
            Player shown = opener == null ? null : Bukkit.getPlayer(opener);
            status = shown == null ? config().getString("supply-drop.status-locked", "")
                    : Messages.apply(config().getString("supply-drop.status-unlocking", ""), "player", shown.getName(),
                    "progress", String.valueOf(progress), "unlock", String.valueOf(unlock));
            progressBar = progress / (float) unlock;
        } else {
            status = Messages.apply(config().getString("supply-drop.status-open", ""), "time", Text.time((remaining + 999) / 1000));
            progressBar = remaining / (float) Math.max(1, despawn);
        }
        bar.update(Messages.apply(config().getString("supply-drop.bossbar-landed", ""), "status", status, "location", location),
                progressBar, scope);
    }

    private List<Player> nearby() {
        double radius = Math.max(1, config().getDouble("supply-drop.unlock-radius", 4));
        Location center = target.clone().add(0.5, 0.5, 0.5);
        List<Player> list = new ArrayList<>();
        for (Player player : center.getWorld().getPlayers()) {
            if (!player.isDead() && player.getGameMode() != GameMode.SPECTATOR && !plugin.duels().inDuel(player)
                    && player.getLocation().distanceSquared(center) <= radius * radius) {
                list.add(player);
            }
        }
        return list;
    }

    private void land() {
        Block block = target.getBlock();
        block.setType(Material.CHEST);
        chest = block;
        if (block.getState() instanceof Chest state) {
            fill(state.getBlockInventory());
        }
        World world = target.getWorld();
        world.strikeLightningEffect(target);
        world.spawnParticle(Particle.EXPLOSION, target.clone().add(0.5, 0.5, 0.5), 3, 0.5, 0.5, 0.5, 0);
        Fx.dust(target.clone().add(0.5, 1, 0.5), Fx.RED, 2f, 60, 1.2);
        Fx.sound(target, "entity.generic.explode:1:1.2");
        landedAt = System.currentTimeMillis();
        state = State.LANDED;
        plugin.msg().broadcast("drop-landed", "location", Locs.pretty(target),
                "time", Text.time(Durations.seconds(config().getString("supply-drop.unlock-time", "10s"), 10)));
    }

    private void fill(Inventory inventory) {
        List<ItemStack> items = new ArrayList<>();
        for (Map<?, ?> map : config().getMapList("supply-drop.loot")) {
            if (!ItemParser.roll(map)) {
                continue;
            }
            ItemStack item = ItemParser.parse(map, plugin.getLogger(), "events.yml supply-drop.loot");
            if (item != null) {
                items.add(item);
            }
        }
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < inventory.getSize(); i++) {
            slots.add(i);
        }
        Collections.shuffle(slots);
        for (int i = 0; i < items.size() && i < slots.size(); i++) {
            inventory.setItem(slots.get(i), items.get(i));
        }
    }

    private void interrupt(Player player, String reasonKey) {
        boolean damage = reasonKey.equals("reason-damage");
        if (!config().getBoolean(damage ? "supply-drop.reset-on-damage" : "supply-drop.reset-on-leave", true)) {
            return;
        }
        if (player != null && progress > 0) {
            plugin.msg().send(player, "drop-interrupted", "reason", plugin.msg().raw(reasonKey));
            Fx.sound(player, "block.note_block.bass:1:0.6");
        }
        progress = 0;
        if (!damage) {
            opener = null;
        }
    }

    private void unlock(Player player) {
        state = State.OPEN;
        opener = player.getUniqueId();
        plugin.msg().broadcast("drop-unlocked", "player", player.getName());
        Fx.sound(target, "block.chest.open:1:0.8");
        Fx.burst(target.clone().add(0.5, 1, 0.5), Particle.TOTEM_OF_UNDYING, 50);
        Rewards.give(plugin, player, config().getConfigurationSection("supply-drop.rewards"));
        if (chest.getState() instanceof Chest state) {
            player.openInventory(state.getBlockInventory());
        }
    }

    private boolean isDropChest(Block block) {
        return chest != null && block != null && block.equals(chest);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || !isDropChest(event.getClickedBlock()) || state != State.LANDED) {
            return;
        }
        event.setCancelled(true);
        plugin.msg().send(event.getPlayer(), "drop-locked",
                "time", Text.time(Durations.seconds(config().getString("supply-drop.unlock-time", "10s"), 10)));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (isDropChest(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isDropChest);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isDropChest);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent event) {
        if (state == State.LANDED && chest != null && event.getSource().getLocation() != null
                && event.getSource().getLocation().getBlock().equals(chest)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (state == State.LANDED && opener != null && event.getEntity() instanceof Player player
                && player.getUniqueId().equals(opener) && event.getFinalDamage() > 0) {
            interrupt(player, "reason-damage");
        }
    }

    public void shutdown() {
        cleanup();
    }
}
