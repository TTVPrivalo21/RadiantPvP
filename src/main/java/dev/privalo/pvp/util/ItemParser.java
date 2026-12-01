package dev.privalo.pvp.util;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;

/**
 * Builds items from YAML maps: material, amount (number or a min-max range), name, lore, enchants {key: level},
 * unbreakable, potion (base potion type) and chance (0-1, handled by {@link #roll}).
 */
public final class ItemParser {

    private ItemParser() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    /** Null (with a warning) when the material is missing or invalid. */
    public static ItemStack parse(Map<?, ?> map, Logger logger, String where) {
        if (map == null) {
            return null;
        }
        Material material = Material.matchMaterial(String.valueOf(map.get("material")));
        if (material == null || !material.isItem() || material.isAir()) {
            logger.warning(where + ": material inválido '" + map.get("material") + "'.");
            return null;
        }
        ItemStack item = new ItemStack(material, Math.max(1, Math.min(material.getMaxStackSize(), amount(map.get("amount")))));
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        Object name = map.get("name");
        if (name != null) {
            meta.itemName(Text.parse(String.valueOf(name)));
        }
        Object lore = map.get("lore");
        if (lore instanceof List<?> lines) {
            List<net.kyori.adventure.text.Component> components = new ArrayList<>();
            for (Object line : lines) {
                components.add(Text.parse("<!italic>" + line));
            }
            meta.lore(components);
        }
        Object enchants = map.get("enchants");
        if (enchants instanceof ConfigurationSection section) {
            // maps nested inside a configuration section come back as sections, not as plain maps
            enchants = section.getValues(false);
        }
        if (enchants instanceof Map<?, ?> enchantMap) {
            for (Map.Entry<?, ?> entry : enchantMap.entrySet()) {
                NamespacedKey key = NamespacedKey.fromString(String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT));
                Enchantment enchantment = key == null ? null
                        : io.papermc.paper.registry.RegistryAccess.registryAccess().getRegistry(io.papermc.paper.registry.RegistryKey.ENCHANTMENT).get(key);
                if (enchantment == null) {
                    logger.warning(where + ": encantamiento desconocido '" + entry.getKey() + "'.");
                    continue;
                }
                meta.addEnchant(enchantment, Math.max(1, number(entry.getValue(), 1)), true);
            }
        }
        if (Boolean.TRUE.equals(map.get("unbreakable"))) {
            meta.setUnbreakable(true);
        }
        Object potion = map.get("potion");
        if (potion != null && meta instanceof PotionMeta potionMeta) {
            NamespacedKey key = NamespacedKey.fromString(String.valueOf(potion).toLowerCase(Locale.ROOT));
            PotionType type = key == null ? null : Registry.POTION.get(key);
            if (type == null) {
                logger.warning(where + ": poción desconocida '" + potion + "'.");
            } else {
                potionMeta.setBasePotionType(type);
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    /** True when an entry with "chance" should be included this time. */
    public static boolean roll(Map<?, ?> map) {
        Object chance = map.get("chance");
        if (chance == null) {
            return true;
        }
        double value;
        try {
            value = Double.parseDouble(String.valueOf(chance));
        } catch (NumberFormatException ex) {
            return true;
        }
        return ThreadLocalRandom.current().nextDouble() < value;
    }

    /** 1, "3" or "2-5" (random inclusive). */
    static int amount(Object raw) {
        if (raw == null) {
            return 1;
        }
        String text = String.valueOf(raw).trim();
        int dash = text.indexOf('-');
        if (dash > 0) {
            int min = number(text.substring(0, dash), 1);
            int max = number(text.substring(dash + 1), min);
            if (max < min) {
                int swap = min;
                min = max;
                max = swap;
            }
            return ThreadLocalRandom.current().nextInt(min, max + 1);
        }
        return number(text, 1);
    }

    static int number(Object raw, int fallback) {
        if (raw instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
