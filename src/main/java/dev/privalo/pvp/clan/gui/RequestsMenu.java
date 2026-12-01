package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.util.Text;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** Join requests for officers/leaders: left click accepts, right click denies. */
public final class RequestsMenu extends Menu {

    private final int page;

    public RequestsMenu(RadiantPvP plugin, Player viewer) {
        this(plugin, viewer, 0);
    }

    public RequestsMenu(RadiantPvP plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = page;
    }

    @Override
    protected String title() {
        return items().title("requests");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        set(49, items().button("back"), click -> new MainMenu(plugin, viewer).open());
        ClanManager clans = plugin.clans();
        Clan clan = clans.clanOf(viewer.getUniqueId());
        if (clan == null) {
            return;
        }
        List<ClanManager.JoinRequest> requests = clans.requestsOf(clan);
        if (requests.isEmpty()) {
            set(22, items().button("no-requests"), null);
            return;
        }
        long now = System.currentTimeMillis();
        paged(requests, page, request -> items().head("request", request.player(), "player", request.name(),
                "time", Text.time((request.expiresAt() - now + 999) / 1000)), request -> click -> {
            if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                clans.denyRequest(viewer, request.player());
            } else {
                clans.acceptRequest(viewer, request.player());
            }
            open();
        }, next -> new RequestsMenu(plugin, viewer, next).open());
    }
}
