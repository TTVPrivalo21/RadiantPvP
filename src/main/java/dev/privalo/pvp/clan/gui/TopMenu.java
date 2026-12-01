package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.entity.Player;

import java.util.List;

/** Visual clan ranking; the hopper cycles the order (ELO → wins → kills). */
public final class TopMenu extends Menu {

    private static final int ROWS = 6;

    private final ClanManager.Sort sort;

    public TopMenu(RadiantPvP plugin, Player viewer, ClanManager.Sort sort) {
        super(plugin, viewer);
        this.sort = sort;
    }

    @Override
    protected String title() {
        return items().title("top", "sort", sort.label());
    }

    @Override
    protected int rows() {
        return ROWS;
    }

    @Override
    protected void build() {
        set(48, items().button("back"), click -> new MainMenu(plugin, viewer).open());
        set(50, items().button("top-sort", "sort", sort.label()), click -> new TopMenu(plugin, viewer, sort.next()).open());
        ClanManager clans = plugin.clans();
        int[] slots = innerSlots(ROWS);
        List<Clan> top = clans.top(sort, slots.length);
        if (top.isEmpty()) {
            set(22, items().button("top-empty"), null);
            return;
        }
        for (int i = 0; i < top.size(); i++) {
            Clan clan = top.get(i);
            String[] kv = {"rank", String.valueOf(i + 1), "clan", clan.name(), "tag", clan.tag(),
                    "elo", String.valueOf(clans.elo(clan)), "wins", String.valueOf(clan.duelWins()),
                    "kills", String.valueOf(clan.kills()), "members", String.valueOf(clan.size())};
            ItemStack item = items().button("top-entry", kv);
            item.setAmount(Math.min(64, i + 1));
            set(slots[i], item, null);
        }
    }
}
