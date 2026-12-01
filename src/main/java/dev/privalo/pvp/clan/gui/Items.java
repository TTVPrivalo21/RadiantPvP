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
        String material = section == null ? "PAPER" : section.getString("material", "PAPER");
        return build(material, section == null ? key : section.getString("name", key),
                section == null ? List.of() : section.getStringList("lore"), kv);
    }

    /** Any material/name/lore combination (flags use their own material and name from clans.yml → flags). */
    public ItemStack build(String materialName, String name, List<String> lore, String... kv) {
        Material material = Material.matchMaterial(materialName == null ? "PAPER" : materialName);
        if (material == null || material.isAir() || !material.isItem()) {
            material = Material.PAPER;
        }
        return decorate(new ItemStack(material), name, lore, kv);
    }

    /** Puts the name and lore of gui.items.&lt;key&gt; on an existing item (e.g. the clan's own banner). */
    public ItemStack decorate(ItemStack base, String key, String... kv) {
        ConfigurationSection section = plugin.clansConfig().getConfigurationSection("gui.items." + key);
        return decorate(base, section == null ? key : section.getString("name", key),
                section == null ? List.of() : section.getStringList("lore"), kv);
    }

    private ItemStack decorate(ItemStack item, String name, List<String> loreLines, String... kv) {
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(name, kv));
        List<Component> lore = new ArrayList<>();
        for (String line : loreLines) {
            lore.add(line(line, kv));
        }
        meta.lore(lore);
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
