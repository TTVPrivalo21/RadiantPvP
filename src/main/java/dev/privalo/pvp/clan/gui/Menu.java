package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * Base of every clan GUI. The menu itself is the {@link InventoryHolder}, so clicks can be recognised
 * reliably and every item movement is cancelled by {@link MenuManager}.
 */
public abstract class Menu implements InventoryHolder {

    protected final RadiantPvP plugin;
    protected final Player viewer;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
    private Inventory inventory;

    protected Menu(RadiantPvP plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    protected abstract String title();

    protected abstract int rows();

    /** Fills the inventory with {@link #set}. */
    protected abstract void build();

    protected Items items() {
        return plugin.menus().items();
    }

    /** (Re)builds and shows the menu. */
    public void open() {
        actions.clear();
        inventory = Bukkit.createInventory(this, Math.max(1, Math.min(6, rows())) * 9, Text.parse(title()));
        ItemStack filler = items().filler();
        int size = inventory.getSize();
        for (int slot = 0; slot < size; slot++) {
            int row = slot / 9;
            int column = slot % 9;
            if (row == 0 || row == size / 9 - 1 || column == 0 || column == 8) {
                inventory.setItem(slot, filler);
            }
        }
        build();
        viewer.openInventory(inventory);
        plugin.menus().track(viewer, this);
    }

    protected void set(int slot, ItemStack item, Consumer<ClickType> action) {
        if (slot < 0 || slot >= inventory.getSize()) {
            return;
        }
        inventory.setItem(slot, item);
        if (action != null) {
            actions.put(slot, action);
        } else {
            actions.remove(slot);
        }
    }

    /** Called by the manager for a click inside this menu's own inventory. */
    void click(int slot, ClickType type) {
        Consumer<ClickType> action = actions.get(slot);
        if (action != null) {
            action.accept(type);
        }
    }

    /** Slots inside the red border, row by row. */
    protected static int[] innerSlots(int rows) {
        int[] slots = new int[Math.max(0, (rows - 2) * 7)];
        int index = 0;
        for (int row = 1; row < rows - 1; row++) {
            for (int column = 1; column < 8; column++) {
                slots[index++] = row * 9 + column;
            }
        }
        return slots;
    }

    /**
     * Places one page of entries in the inner slots of a 6-row menu, with previous/next arrows (slots 45 and 53)
     * that call {@code openPage} with the new page number.
     */
    protected <T> void paged(List<T> entries, int page, Function<T, ItemStack> icon,
                             Function<T, Consumer<ClickType>> action, IntConsumer openPage) {
        int[] slots = innerSlots(6);
        int pages = Math.max(1, (entries.size() + slots.length - 1) / slots.length);
        int current = Math.max(0, Math.min(page, pages - 1));
        int start = current * slots.length;
        for (int i = 0; i < slots.length && start + i < entries.size(); i++) {
            T entry = entries.get(start + i);
            set(slots[i], icon.apply(entry), action.apply(entry));
        }
        String pageText = String.valueOf(current + 1);
        String pagesText = String.valueOf(pages);
        if (current > 0) {
            set(45, items().button("previous", "page", pageText, "pages", pagesText), click -> openPage.accept(current - 1));
        }
        if (current < pages - 1) {
            set(53, items().button("next", "page", pageText, "pages", pagesText), click -> openPage.accept(current + 1));
        }
    }

    protected void close() {
        viewer.closeInventory();
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
