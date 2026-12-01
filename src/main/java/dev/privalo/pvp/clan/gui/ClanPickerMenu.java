package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;

/** Every other clan: left click asks for an alliance, right click declares it an enemy. */
public final class ClanPickerMenu extends Menu {

    private final int page;

    public ClanPickerMenu(RadiantPvP plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = page;
    }

    @Override
    protected String title() {
        return items().title("picker");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        set(49, items().button("back"), click -> new RelationsMenu(plugin, viewer).open());
        ClanManager clans = plugin.clans();
        Clan own = clans.clanOf(viewer.getUniqueId());
        if (own == null) {
            return;
        }
        List<Clan> others = new ArrayList<>(clans.top(ClanManager.Sort.ELO, Integer.MAX_VALUE));
        others.remove(own);
        if (others.isEmpty()) {
            set(22, items().button("top-empty"), null);
            return;
        }
        paged(others, page, target -> {
            String[] base = clans.placeholders(target, null);
            String relation = clans.allied(own, target) ? clans.msg().raw("relation-ally")
                    : own.enemies().contains(target.id()) ? clans.msg().raw("relation-enemy") : clans.msg().raw("relation-neutral");
            String[] kv = java.util.Arrays.copyOf(base, base.length + 2);
            kv[base.length] = "relation";
            kv[base.length + 1] = relation;
            return items().button("picker-entry", kv);
        }, target -> click -> {
            if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                clans.enemy(viewer, target);
            } else {
                clans.ally(viewer, target);
            }
            open();
        }, next -> new ClanPickerMenu(plugin, viewer, next).open());
    }
}
