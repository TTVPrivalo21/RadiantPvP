package dev.privalo.pvp.clan.gui.admin;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.ClanRole;
import dev.privalo.pvp.clan.gui.ConfirmMenu;
import dev.privalo.pvp.clan.gui.FlagsMenu;
import dev.privalo.pvp.clan.gui.Menu;
import dev.privalo.pvp.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;
import java.util.UUID;

/**
 * Administration of one clan, online or offline members alike: left click a member = make leader,
 * right click = kick (both confirmed); flags, shared chest, bank info and disband (confirmed).
 */
public final class AdminClanMenu extends Menu {

    private final UUID clanId;

    public AdminClanMenu(RadiantPvP plugin, Player viewer, UUID clanId) {
        super(plugin, viewer);
        this.clanId = clanId;
    }

    @Override
    protected String title() {
        Clan clan = plugin.clans().clan(clanId);
        return items().title("admin-clan", "clan", clan == null ? "-" : clan.name(), "tag", clan == null ? "-" : clan.tag());
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        set(45, items().button("back"), click -> new ClanListMenu(plugin, viewer, 0).open());
        ClanManager clans = plugin.clans();
        Clan clan = clans.clan(clanId);
        if (clan == null || !viewer.hasPermission("radiantpvp.admin")) {
            return;
        }
        String[] kv = clans.placeholders(clan, null);
        set(4, items().button("summary", kv), null);
        List<Clan.Member> members = clan.members();
        int[] slots = innerSlots(6);
        for (int i = 0; i < members.size() && i < slots.length; i++) {
            Clan.Member member = members.get(i);
            String status = clans.msg().raw(Bukkit.getPlayer(member.uuid()) != null ? "member-online" : "member-offline");
            set(slots[i], items().head("admin-member", member.uuid(), "player", member.name(),
                    "role", clans.roleName(member.role()), "elo", String.valueOf(member.elo()), "status", status), click -> {
                if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                    new ConfirmMenu(plugin, viewer, Messages.apply(clans.msg().raw("action-kick"), "player", member.name()), () -> {
                        Clan current = clans.clan(clanId);
                        if (current != null && current.isMember(member.uuid())) {
                            clans.adminKick(viewer, current, current.member(member.uuid()));
                        }
                        reopen();
                    }, this::open).open();
                } else if (member.role() != ClanRole.LEADER) {
                    new ConfirmMenu(plugin, viewer, Messages.apply(clans.msg().raw("action-leader"), "player", member.name()), () -> {
                        Clan current = clans.clan(clanId);
                        if (current != null && current.isMember(member.uuid())) {
                            clans.adminSetLeader(viewer, current, current.member(member.uuid()));
                        }
                        reopen();
                    }, this::open).open();
                }
            });
        }
        set(47, items().button("flags", kv), click -> new FlagsMenu(plugin, viewer, clanId, true).open());
        set(48, items().button("admin-chest", kv), click -> {
            Clan current = clans.clan(clanId);
            if (current != null) {
                clans.chests().open(viewer, current);
            }
        });
        set(50, items().button("admin-bank", kv), null);
        set(51, items().button("disband", kv), click -> new ConfirmMenu(plugin, viewer,
                Messages.apply(clans.msg().raw("action-admin-disband"), "clan", clan.name()), () -> {
            Clan current = clans.clan(clanId);
            if (current != null) {
                clans.adminDisband(viewer, current);
            }
            new ClanListMenu(plugin, viewer, 0).open();
        }, this::open).open());
    }

    /** Back to this clan, or to the list when the clan no longer exists. */
    private void reopen() {
        if (plugin.clans().clan(clanId) != null) {
            open();
        } else {
            new ClanListMenu(plugin, viewer, 0).open();
        }
    }
}
