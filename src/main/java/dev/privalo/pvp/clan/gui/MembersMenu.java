package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanRole;
import dev.privalo.pvp.stats.PlayerStats;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;

/** Member list with heads; clicking someone of lower rank opens their management menu. */
public final class MembersMenu extends Menu {

    private static final int ROWS = 6;

    public MembersMenu(RadiantPvP plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        Clan clan = plugin.clans().clanOf(viewer.getUniqueId());
        return items().title("members", "clan", clan == null ? "-" : clan.name());
    }

    @Override
    protected int rows() {
        return ROWS;
    }

    @Override
    protected void build() {
        set(49, items().button("back"), click -> new MainMenu(plugin, viewer).open());
        Clan clan = plugin.clans().clanOf(viewer.getUniqueId());
        if (clan == null) {
            return;
        }
        ClanRole own = clan.member(viewer.getUniqueId()).role();
        List<Clan.Member> members = clan.members();
        int[] slots = innerSlots(ROWS);
        for (int i = 0; i < members.size() && i < slots.length; i++) {
            Clan.Member member = members.get(i);
            Player online = Bukkit.getPlayer(member.uuid());
            PlayerStats stats = plugin.stats().cached(member.uuid());
            String status = plugin.clans().msg().raw(online != null ? "member-online" : "member-offline");
            String[] kv = {"player", member.name(), "role", plugin.clans().roleName(member.role()),
                    "elo", String.valueOf(stats != null ? stats.elo() : member.elo()), "status", status};
            boolean manageable = own.weight() > member.role().weight();
            set(slots[i], items().head("member", member.uuid(), kv),
                    manageable ? click -> new MemberMenu(plugin, viewer, member.uuid()).open() : null);
        }
    }
}
