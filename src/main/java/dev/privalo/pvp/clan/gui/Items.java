package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.util.Messages;
import dev.privalo.pvp.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** GUI buttons built from clans.yml → gui.items.&lt;key&gt; (material, name, lore with %placeholders%). */
public final class Items {

    private final RadiantPvP plugin;

    Items(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    public String title(String key, String... kv) {
        return Messages.apply(plugin.clansConfig().getString("gui.titles." + key, key), kv);
    }

    public ItemStack filler() {
        Material material = Material.matchMaterial(plugin.clansConfig().getString("gui.filler", "RED_STAINED_GLASS_PANE"));
        ItemStack item = new ItemStack(material == null || material.isAir() ? Material.RED_STAINED_GLASS_PANE : material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(" "));
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack button(String key, String... kv) {
        ConfigurationSection section = plugin.clansConfig().getConfigurationSection("gui.items." + key);
        Material material = section == null ? null : Material.matchMaterial(section.getString("material", "PAPER"));
        if (material == null || material.isAir()) {
            material = Material.PAPER;
        }
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(section == null ? key : section.getString("name", key), kv));
        if (section != null) {
            List<Component> lore = new ArrayList<>();
            for (String line : section.getStringList("lore")) {
                lore.add(line(line, kv));
            }
            meta.lore(lore);
        }
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    /** Same as {@link #button} but showing the given player's skin when the material is a head. */
    public ItemStack head(String key, UUID owner, String... kv) {
        ItemStack item = button(key, kv);
        if (item.getType() == Material.PLAYER_HEAD && item.getItemMeta() instanceof SkullMeta skull) {
            skull.setOwningPlayer(Bukkit.getOfflinePlayer(owner));
            item.setItemMeta(skull);
        }
        return item;
    }

    private static Component line(String template, String... kv) {
        return Text.parse("<!italic>" + Messages.apply(template, kv));
    }
}
