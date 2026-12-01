package dev.privalo.pvp.clan.gui.admin;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.gui.Menu;
import org.bukkit.entity.Player;

import java.util.List;

/** /clan admin: every clan on the server (by ELO); click one to administer it. */
public final class ClanListMenu extends Menu {

    private final int page;

    public ClanListMenu(RadiantPvP plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = page;
    }

    @Override
    protected String title() {
        return items().title("admin-clans", "count", String.valueOf(plugin.clans().all().size()));
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        set(49, items().button("back"), click -> new PvpAdminMenu(plugin, viewer).open());
        ClanManager clans = plugin.clans();
        List<Clan> list = clans.top(ClanManager.Sort.ELO, Integer.MAX_VALUE);
        if (list.isEmpty()) {
            set(22, items().button("top-empty"), null);
            return;
        }
        paged(list, page, clan -> items().button("admin-clan-entry", clans.placeholders(clan, null)), clan -> click -> {
            if (viewer.hasPermission("radiantpvp.admin")) {
                new AdminClanMenu(plugin, viewer, clan.id()).open();
            } else {
                close();
            }
        }, next -> new ClanListMenu(plugin, viewer, next).open());
    }
}
