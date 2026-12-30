package dev.privalo.pvp.duel;

import dev.privalo.pvp.RadiantPvP;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps every item of a duel inside the duel. Inventories are given back when it ends, so anything that left them
 * meanwhile (dropped, stored, shot, placed) would exist twice: drops, pickups, containers and entities are blocked,
 * and projectiles and placed blocks are tracked and removed at the end.
 */
final class DuelGuard implements Listener {

    /** Blocks without an inventory screen that keep the item used on them. */
    private static final Set<Material> KEEPERS = EnumSet.of(Material.JUKEBOX, Material.LECTERN, Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE, Material.COMPOSTER, Material.FLOWER_POT, Material.END_PORTAL_FRAME);
    private static final Set<Material> BUCKETS = EnumSet.of(Material.WATER_BUCKET, Material.LAVA_BUCKET);
    /** RadiantGens sellwand: it would sell an inventory that is given back later. */
    private static final NamespacedKey SELLWAND = new NamespacedKey("radiantgens", "wand_tier");

    private final RadiantPvP plugin;
    private final DuelManager duels;
    /** Block → what was there before a duelist changed it (in order). */
    private final Map<Block, Change> changes = new LinkedHashMap<>();
    private final Map<Entity, Object> projectiles = new HashMap<>();
    private final Map<UUID, Long> notices = new HashMap<>();

    private record Change(Object duel, BlockState before) {
    }

    DuelGuard(RadiantPvP plugin, DuelManager duels) {
        this.plugin = plugin;
        this.duels = duels;
    }

    /** Removes what the duel left in the arena: its projectiles and the blocks its players placed. */
    void clean(Object duel) {
        projectiles.entrySet().removeIf(entry -> {
            if (entry.getValue() != duel) {
                return false;
            }
            entry.getKey().remove();
            return true;
        });
        List<Block> mine = new ArrayList<>();
        for (Map.Entry<Block, Change> entry : changes.entrySet()) {
            if (entry.getValue().duel() == duel) {
                mine.add(entry.getKey());
            }
        }
        Collections.reverse(mine);
        for (Block block : mine) {
            changes.remove(block).before().update(true, false);
        }
    }

    private void remember(Object duel, BlockState before) {
        changes.putIfAbsent(before.getBlock(), new Change(duel, before));
    }

    private void block(Player player, Cancellable event) {
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        Long last = notices.get(player.getUniqueId());
        if (last == null || now - last > 1500) {
            notices.put(player.getUniqueId(), now);
            plugin.msg().sendBar(player, "duel-item-blocked");
        }
    }

    // ── items ──

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (duels.inDuel(event.getPlayer())) {
            block(event.getPlayer(), event);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        // whatever a duelist picked up would disappear when their inventory is restored
        if (event.getEntity() instanceof Player player && duels.inDuel(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && duels.inDuel(player)) {
            block(player, event);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!duels.inDuel(player) || (event.getAction() != Action.RIGHT_CLICK_BLOCK && event.getAction() != Action.RIGHT_CLICK_AIR)) {
            return;
        }
        ItemStack item = event.getItem();
        if (item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(SELLWAND)) {
            block(player, event);
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked != null && event.getAction() == Action.RIGHT_CLICK_BLOCK && keepsItems(clicked)) {
            block(player, event);
        }
    }

    private static boolean keepsItems(Block block) {
        Material type = block.getType();
        return KEEPERS.contains(type) || type.name().endsWith("_SHELF") || type.name().startsWith("POTTED_")
                || block.getState(false) instanceof InventoryHolder;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Player) && duels.inDuel(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (duels.inDuel(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    // ── projectiles ──

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        Projectile projectile = event.getEntity();
        Object duel = projectile.getShooter() instanceof Player player ? duels.duelOf(player.getUniqueId()) : null;
        if (duel != null) {
            projectile.setPersistent(false);
            projectiles.put(projectile, duel);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArrow(PlayerPickupArrowEvent event) {
        // arrows and tridents only go back to players of the duel they were shot in
        if (projectiles.get(event.getArrow()) != duels.duelOf(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    // ── blocks and entities ──

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTryPlace(BlockPlaceEvent event) {
        if (!duels.inDuel(event.getPlayer())) {
            return;
        }
        Block placed = event.getBlockPlaced();
        // a container keeps its items and a falling block does not stay where it was placed
        if (placed.getState(false) instanceof Container || placed.getType().hasGravity()) {
            block(event.getPlayer(), event);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Object duel = duels.duelOf(event.getPlayer().getUniqueId());
        if (duel == null) {
            return;
        }
        if (event instanceof BlockMultiPlaceEvent multi) {
            multi.getReplacedBlockStates().forEach(state -> remember(duel, state));
        } else {
            remember(duel, event.getBlockReplacedState());
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (event.getPlayer() != null && !(event.getEntity() instanceof EnderCrystal) && duels.inDuel(event.getPlayer())) {
            block(event.getPlayer(), event);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHanging(HangingPlaceEvent event) {
        if (event.getPlayer() != null && duels.inDuel(event.getPlayer())) {
            block(event.getPlayer(), event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Object duel = duels.duelOf(event.getPlayer().getUniqueId());
        if (duel == null) {
            return;
        }
        if (!BUCKETS.contains(event.getBucket())) {
            block(event.getPlayer(), event);
            return;
        }
        remember(duel, event.getBlock().getState());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        Object duel = duels.duelOf(event.getPlayer().getUniqueId());
        if (duel != null) {
            remember(duel, event.getBlock().getState());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (changes.containsKey(event.getBlock())) {
            event.setDropItems(false);
        }
    }

    private void explode(List<Block> blocks) {
        blocks.removeIf(block -> {
            if (!changes.containsKey(block)) {
                return false;
            }
            block.setType(Material.AIR);
            return true;
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        explode(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        explode(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(changes::containsKey)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(changes::containsKey)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        notices.remove(event.getPlayer().getUniqueId());
    }
}
