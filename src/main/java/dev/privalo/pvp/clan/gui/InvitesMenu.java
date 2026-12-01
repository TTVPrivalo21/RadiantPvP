package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.util.Text;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** Pending invitations: left click accepts, right click denies. */
public final class InvitesMenu extends Menu {

    private static final int ROWS = 5;

    public InvitesMenu(RadiantPvP plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return items().title("invites");
    }

    @Override
    protected int rows() {
        return ROWS;
    }

    @Override
    protected void build() {
        set(40, items().button("back"), click -> new MainMenu(plugin, viewer).open());
        ClanManager clans = plugin.clans();
        List<ClanManager.Invite> invites = clans.invitesOf(viewer.getUniqueId());
        if (invites.isEmpty()) {
            set(22, items().button("no-invites"), null);
            return;
        }
        int[] slots = innerSlots(ROWS);
        long now = System.currentTimeMillis();
        for (int i = 0; i < invites.size() && i < slots.length; i++) {
            ClanManager.Invite invite = invites.get(i);
            Clan clan = clans.clan(invite.clanId());
            if (clan == null) {
                continue;
            }
            String[] kv = {"clan", clan.name(), "tag", clan.tag(), "player", invite.inviter(),
                    "members", String.valueOf(clan.size()), "max", String.valueOf(clans.maxMembers(clan)),
                    "time", Text.time((invite.expiresAt() - now + 999) / 1000)};
            set(slots[i], items().button("invite", kv), click -> {
                if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                    clans.deny(viewer, clan.name());
                    open();
                } else if (clans.accept(viewer, clan.name())) {
                    new MainMenu(plugin, viewer).open();
                } else {
                    open();
                }
            });
        }
    }
}
