package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanRole;
import dev.privalo.pvp.util.Messages;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Actions on one member: promote, demote, kick (confirmed) and hand over leadership (confirmed). */
public final class MemberMenu extends Menu {

    private final UUID target;

    public MemberMenu(RadiantPvP plugin, Player viewer, UUID target) {
        super(plugin, viewer);
        this.target = target;
    }

    private Clan.Member member() {
        Clan clan = plugin.clans().clanOf(viewer.getUniqueId());
        return clan == null ? null : clan.member(target);
    }

    @Override
    protected String title() {
        Clan.Member member = member();
        return items().title("member", "player", member == null ? "?" : member.name(),
                "role", member == null ? "-" : plugin.clans().roleName(member.role()));
    }

    @Override
    protected int rows() {
        return 4;
    }

    @Override
    protected void build() {
        set(31, items().button("back"), click -> new MembersMenu(plugin, viewer).open());
        Clan clan = plugin.clans().clanOf(viewer.getUniqueId());
        Clan.Member member = member();
        if (clan == null || member == null) {
            return;
        }
        ClanRole own = clan.member(viewer.getUniqueId()).role();
        String[] kv = {"player", member.name(), "role", plugin.clans().roleName(member.role()),
                "elo", String.valueOf(member.elo()), "status",
                plugin.clans().msg().raw(org.bukkit.Bukkit.getPlayer(target) != null ? "member-online" : "member-offline")};
        set(13, items().head("member", target, kv), null);
        if (own == ClanRole.LEADER && member.role() == ClanRole.MEMBER) {
            set(20, items().button("promote", kv), click -> {
                plugin.clans().promote(viewer, target);
                open();
            });
        }
        if (own == ClanRole.LEADER && member.role() == ClanRole.OFFICER) {
            set(20, items().button("demote", kv), click -> {
                plugin.clans().demote(viewer, target);
                open();
            });
        }
        if (own.weight() > member.role().weight()) {
            String action = Messages.apply(plugin.clans().msg().raw("action-kick"), "player", member.name());
            set(22, items().button("kick", kv), click -> new ConfirmMenu(plugin, viewer, action, () -> {
                plugin.clans().kick(viewer, target);
                new MembersMenu(plugin, viewer).open();
            }, this::open).open());
        }
        if (own == ClanRole.LEADER) {
            String action = Messages.apply(plugin.clans().msg().raw("action-leader"), "player", member.name());
            set(24, items().button("make-leader", kv), click -> new ConfirmMenu(plugin, viewer, action, () -> {
                plugin.clans().transferLeader(viewer, target);
                new MembersMenu(plugin, viewer).open();
            }, this::open).open());
        }
    }
}
