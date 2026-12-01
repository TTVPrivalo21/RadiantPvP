package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.ClanRole;
import org.bukkit.entity.Player;

/**
 * Main clan menu. With a clan: summary, members, friendly fire, top and leave/disband (confirmed).
 * Without a clan: how to create one, pending invitations and the clan top.
 */
public final class MainMenu extends Menu {

    public MainMenu(RadiantPvP plugin, Player viewer) {
        super(plugin, viewer);
    }

    private ClanManager clans() {
        return plugin.clans();
    }

    @Override
    protected String title() {
        Clan clan = clans().clanOf(viewer.getUniqueId());
        return clan == null ? items().title("main-no-clan") : items().title("main", "clan", clan.name(), "tag", clan.tag());
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected void build() {
        Clan clan = clans().clanOf(viewer.getUniqueId());
        set(40, items().button("close"), click -> close());
        if (clan == null) {
            set(20, items().button("create"), click -> {
                close();
                clans().msg().send(viewer, "create-hint");
            });
            set(22, items().button("invites", "count", String.valueOf(clans().invitesOf(viewer.getUniqueId()).size())),
                    click -> new InvitesMenu(plugin, viewer).open());
            set(24, items().button("top"), click -> new TopMenu(plugin, viewer, ClanManager.Sort.ELO).open());
            return;
        }
        String[] kv = clans().placeholders(clan, viewer);
        ClanRole role = clan.member(viewer.getUniqueId()).role();
        set(13, items().button("summary", kv), null);
        set(20, items().head("members", viewer.getUniqueId(), kv), click -> new MembersMenu(plugin, viewer).open());
        set(22, items().button(clan.friendlyFire() ? "friendly-fire-on" : "friendly-fire-off", kv), click -> {
            if (clans().toggleFriendlyFire(viewer)) {
                open();
            }
        });
        set(24, items().button("top", kv), click -> new TopMenu(plugin, viewer, ClanManager.Sort.ELO).open());
        if (role == ClanRole.LEADER) {
            String action = clans().msg().raw("action-disband");
            set(31, items().button("disband", kv), click -> new ConfirmMenu(plugin, viewer, action, () -> {
                close();
                clans().disband(viewer);
            }, this::open).open());
        } else {
            String action = clans().msg().raw("action-leave");
            set(31, items().button("leave", kv), click -> new ConfirmMenu(plugin, viewer, action, () -> {
                close();
                clans().leave(viewer);
            }, this::open).open());
        }
    }
}
