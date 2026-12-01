package dev.privalo.pvp.clan;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.ItemCodec;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Shared, persistent clan chest: one live inventory per clan (every viewer edits the same items), saved into the
 * clan on close and on every flush. Its size grows with the chest upgrade up to 6 rows (54 slots).
 */
public final class ClanChests implements Listener {

    /** Holder that marks an inventory as a clan chest. */
    public static final class Holder implements InventoryHolder {
        private final UUID clanId;
        private Inventory inventory;

        private Holder(UUID clanId) {
            this.clanId = clanId;
        }

        public UUID clanId() {
            return clanId;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final RadiantPvP plugin;
    private final Map<UUID, Holder> loaded = new HashMap<>();

    public ClanChests(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    /** Rows the chest has at its current upgrade level (1-6). */
    public int rows(Clan clan) {
        int base = plugin.clansConfig().getInt("upgrades.chest.base-rows", 1);
        return Math.max(1, Math.min(6, base + clan.chestLevel()));
    }

    private Inventory inventory(Clan clan) {
        Holder holder = loaded.get(clan.id());
        int size = rows(clan) * 9;
        if (holder != null && holder.inventory.getSize() == size) {
            return holder.inventory;
        }
        ItemStack[] items;
        if (holder != null) {
            items = holder.inventory.getContents();
            close(holder);
        } else {
            items = ItemCodec.decodeAll(clan.chest(), Math.max(size, ItemCodec.slots(clan.chest())), plugin.getLogger());
        }
        holder = new Holder(clan.id());
        String title = Messages.apply(plugin.clansConfig().getString("gui.titles.chest", "%clan%"), "clan", clan.name(),
                "tag", clan.tag(), "slots", String.valueOf(size));
        holder.inventory = Bukkit.createInventory(holder, size, Text.parse(title));
        for (int i = 0; i < items.length && i < size; i++) {
            holder.inventory.setItem(i, items[i]);
        }
        loaded.put(clan.id(), holder);
        return holder.inventory;
    }

    /** Opens the chest; access rules are checked by the caller. */
    public void open(Player player, Clan clan) {
        player.openInventory(inventory(clan));
    }

    /** Copies the live inventory into the clan (before saving). */
    public void sync(Clan clan) {
        Holder holder = loaded.get(clan.id());
        if (holder != null) {
            clan.chest(ItemCodec.encodeAll(holder.inventory.getContents()));
        }
    }

    public void syncAll() {
        for (Holder holder : loaded.values()) {
            Clan clan = plugin.clans().clan(holder.clanId);
            if (clan != null) {
                clan.chest(ItemCodec.encodeAll(holder.inventory.getContents()));
            }
        }
    }

    /** True when every slot from {@code rows*9} on is empty (so the chest can shrink without losing items). */
    public boolean fits(Clan clan, int rows) {
        sync(clan);
        ItemStack[] items = ItemCodec.decodeAll(clan.chest(), ItemCodec.slots(clan.chest()), plugin.getLogger());
        for (int i = rows * 9; i < items.length; i++) {
            if (items[i] != null && !items[i].getType().isAir()) {
                return false;
            }
        }
        return true;
    }

    /** After an upgrade: viewers are closed and the next open uses the new size with the same items. */
    public void resize(Clan clan) {
        Holder holder = loaded.remove(clan.id());
        if (holder != null) {
            clan.chest(ItemCodec.encodeAll(holder.inventory.getContents()));
            close(holder);
        }
    }

    /** The clan was disbanded: viewers are closed and the chest is forgotten. */
    public void discard(UUID clanId) {
        Holder holder = loaded.remove(clanId);
        if (holder != null) {
            close(holder);
        }
    }

    /** Closes the chest for one player (kicked / left). */
    public void closeFor(Player player) {
        if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Holder) {
            player.closeInventory();
        }
    }

    private static void close(Holder holder) {
        for (HumanEntity viewer : new ArrayList<>(holder.inventory.getViewers())) {
            viewer.closeInventory();
        }
    }

    public void shutdown() {
        syncAll();
        List<Holder> holders = new ArrayList<>(loaded.values());
        for (Holder holder : holders) {
            close(holder);
        }
        loaded.clear();
    }

    private boolean allowed(HumanEntity entity, Holder holder) {
        Clan clan = plugin.clans().clan(holder.clanId);
        if (clan == null || !(entity instanceof Player player)) {
            return false;
        }
        return player.hasPermission("radiantpvp.admin") || plugin.clans().canUseChest(player, clan);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Holder holder && !allowed(event.getWhoClicked(), holder)) {
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(plugin, () -> event.getWhoClicked().closeInventory());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Holder holder && !allowed(event.getWhoClicked(), holder)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHopper(InventoryMoveItemEvent event) {
        if (event.getSource().getHolder(false) instanceof Holder || event.getDestination().getHolder(false) instanceof Holder) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Holder holder)) {
            return;
        }
        Clan clan = plugin.clans().clan(holder.clanId);
        if (clan == null) {
            loaded.remove(holder.clanId);
            return;
        }
        clan.chest(ItemCodec.encodeAll(holder.inventory.getContents()));
        // keep it loaded while someone else still looks at it; otherwise free it
        Bukkit.getScheduler().runTask(plugin, () -> {
            Holder current = loaded.get(holder.clanId);
            if (current == holder && holder.inventory.getViewers().isEmpty()) {
                loaded.remove(holder.clanId);
            }
        });
    }
}
