package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanFlag;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.gui.admin.AdminClanMenu;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * Clan flags: one button per flag showing its state and the rank needed to change it.
 * In admin mode every flag can be changed regardless of rank.
 */
public final class FlagsMenu extends Menu {

    private static final int[] SLOTS = {19, 20, 21, 23, 24, 25};

    private final UUID clanId;
    private final boolean admin;

    public FlagsMenu(RadiantPvP plugin, Player viewer, UUID clanId, boolean admin) {
        super(plugin, viewer);
        this.clanId = clanId;
        this.admin = admin;
    }

    @Override
    protected String title() {
        Clan clan = plugin.clans().clan(clanId);
        return items().title("flags", "clan", clan == null ? "-" : clan.name());
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected void build() {
        set(40, items().button("back"), click -> back());
        ClanManager clans = plugin.clans();
        Clan clan = clans.clan(clanId);
        if (clan == null) {
            return;
        }
        ClanFlag[] flags = ClanFlag.values();
        for (int i = 0; i < flags.length && i < SLOTS.length; i++) {
            ClanFlag flag = flags[i];
            boolean on = clan.flag(flag);
            ConfigurationSection section = plugin.clansConfig().getConfigurationSection("flags." + flag.key());
            String material = section == null ? "PAPER" : section.getString(on ? "material" : "material-off",
                    section.getString("material", "PAPER"));
            ConfigurationSection state = plugin.clansConfig().getConfigurationSection("gui.items." + (on ? "flag-on" : "flag-off"));
            List<String> lore = state == null ? List.of() : state.getStringList("lore");
            String name = state == null ? "%flag%" : state.getString("name", "%flag%");
            String[] kv = {"flag", clans.flagName(flag), "description", section == null ? "" : section.getString("description", ""),
                    "state", clans.word(on), "role", clans.roleName(clans.flagRole(flag))};
            set(SLOTS[i], items().build(material, name, lore, kv), click -> {
                if (admin) {
                    if (viewer.hasPermission("radiantpvp.admin") && clans.clan(clanId) != null) {
                        clans.setFlag(clan, flag, !clan.flag(flag), viewer.getName());
                    }
                } else {
                    clans.toggleFlag(viewer, flag);
                }
                open();
            });
        }
    }

    private void back() {
        if (admin) {
            new AdminClanMenu(plugin, viewer, clanId).open();
        } else {
            new MainMenu(plugin, viewer).open();
        }
    }
}
