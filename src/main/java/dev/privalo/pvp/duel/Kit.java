package dev.privalo.pvp.duel;

import dev.privalo.pvp.util.ItemParser;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** A duel kit from duels.yml (armor + items with optional slots). */
public final class Kit {

    /** Name of the pseudo-kit that keeps the player's own inventory. */
    public static final String INVENTORY = "inventory";

    private final String name;
    private final ItemStack helmet;
    private final ItemStack chestplate;
    private final ItemStack leggings;
    private final ItemStack boots;
    private final ItemStack offhand;
    private final List<ItemStack> items = new ArrayList<>();
    private final List<Integer> slots = new ArrayList<>();

    private Kit(String name, ItemStack helmet, ItemStack chestplate, ItemStack leggings, ItemStack boots, ItemStack offhand) {
        this.name = name;
        this.helmet = helmet;
        this.chestplate = chestplate;
        this.leggings = leggings;
        this.boots = boots;
        this.offhand = offhand;
    }

    public static Kit load(String name, ConfigurationSection section, Logger logger) {
        String where = "duels.yml kits." + name;
        ConfigurationSection armor = section.getConfigurationSection("armor");
        Kit kit = new Kit(name, piece(armor, "helmet", logger, where), piece(armor, "chestplate", logger, where),
                piece(armor, "leggings", logger, where), piece(armor, "boots", logger, where), piece(armor, "offhand", logger, where));
        for (Map<?, ?> map : section.getMapList("items")) {
            ItemStack item = ItemParser.parse(map, logger, where);
            if (item == null) {
                continue;
            }
            Object slot = map.get("slot");
            int index = -1;
            if (slot instanceof Number number) {
                index = number.intValue();
            }
            kit.items.add(item);
            kit.slots.add(index >= 0 && index < 36 ? index : -1);
        }
        return kit;
    }

    private static ItemStack piece(ConfigurationSection armor, String key, Logger logger, String where) {
        if (armor == null) {
            return null;
        }
        ConfigurationSection section = armor.getConfigurationSection(key);
        return section == null ? null : ItemParser.parse(section.getValues(false), logger, where + ".armor." + key);
    }

    public String name() {
        return name;
    }

    /** Clears the inventory and gives the kit. */
    public void apply(Player player) {
        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        inventory.setHelmet(clone(helmet));
        inventory.setChestplate(clone(chestplate));
        inventory.setLeggings(clone(leggings));
        inventory.setBoots(clone(boots));
        inventory.setItemInOffHand(clone(offhand));
        List<ItemStack> overflow = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            int slot = slots.get(i);
            ItemStack item = items.get(i).clone();
            if (slot >= 0 && inventory.getItem(slot) == null) {
                inventory.setItem(slot, item);
            } else {
                overflow.add(item);
            }
        }
        for (ItemStack item : overflow) {
            inventory.addItem(item);
        }
        player.updateInventory();
    }

    private static ItemStack clone(ItemStack item) {
        return item == null ? null : item.clone();
    }
}
