package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.ClanRole;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

/**
 * Main clan menu. With a clan: summary (with the clan banner), members, flags, relations, chest, home,
 * bank &amp; upgrades, join requests, top and leave/disband (confirmed).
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
        return 6;
    }

    @Override
    protected void build() {
        Clan clan = clans().clanOf(viewer.getUniqueId());
        set(49, items().button("close"), click -> close());
        if (clan == null) {
            set(20, items().button("create"), click -> {
                close();
                clans().msg().send(viewer, "create-hint");
            });
            set(22, items().button("invites", "count", String.valueOf(clans().invitesOf(viewer.getUniqueId()).size())),
                    click -> new InvitesMenu(plugin, viewer).open());
            set(24, items().button("top"), click -> new TopMenu(plugin, viewer, ClanManager.Sort.ELO).open());
            set(31, items().button("join-info"), click -> {
                close();
                clans().msg().send(viewer, "join-hint");
            });
            return;
        }
        String[] kv = clans().placeholders(clan, viewer);
        ClanRole role = clan.member(viewer.getUniqueId()).role();
        ItemStack banner = clans().bannerItem(clan);
        set(13, banner == null ? items().button("summary", kv) : items().decorate(banner, "summary", kv), null);
        set(19, items().head("members", viewer.getUniqueId(), kv), click -> new MembersMenu(plugin, viewer).open());
        set(20, items().button("flags", kv), click -> new FlagsMenu(plugin, viewer, clan.id(), false).open());
        set(21, items().button("relations", kv), click -> new RelationsMenu(plugin, viewer).open());
        // opening the chest replaces this menu; the close event untracks it
        set(23, items().button("chest", kv), click -> clans().openChest(viewer));
        set(24, items().button("home", kv), click -> {
            if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                if (clans().setHome(viewer)) {
                    open();
                }
                return;
            }
            close();
            clans().home(viewer);
        });
        set(25, items().button("upgrades", kv), click -> new UpgradesMenu(plugin, viewer).open());
        if (role.atLeast(ClanRole.OFFICER)) {
            set(30, items().button("requests", "count", String.valueOf(clans().requestsOf(clan).size())),
                    click -> new RequestsMenu(plugin, viewer).open());
        }
        set(32, items().button("top", kv), click -> new TopMenu(plugin, viewer, ClanManager.Sort.ELO).open());
        if (role == ClanRole.LEADER) {
            String action = clans().msg().raw("action-disband");
            set(40, items().button("disband", kv), click -> new ConfirmMenu(plugin, viewer, action, () -> {
                close();
                clans().disband(viewer);
            }, this::open).open());
        } else {
            String action = clans().msg().raw("action-leave");
            set(40, items().button("leave", kv), click -> new ConfirmMenu(plugin, viewer, action, () -> {
                close();
                clans().leave(viewer);
            }, this::open).open());
        }
    }
}
