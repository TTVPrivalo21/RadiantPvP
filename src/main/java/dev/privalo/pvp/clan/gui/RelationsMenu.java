package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.util.Messages;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Alliances and rivalries. Row 2: allies (click = break alliance, confirmed). Row 3: enemies (click = make peace).
 * Row 4: incoming alliance requests (left = accept, right = ignore). "Declare relation" opens the clan picker.
 */
public final class RelationsMenu extends Menu {

    public RelationsMenu(RadiantPvP plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        Clan clan = plugin.clans().clanOf(viewer.getUniqueId());
        return items().title("relations", "clan", clan == null ? "-" : clan.name());
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        set(48, items().button("back"), click -> new MainMenu(plugin, viewer).open());
        ClanManager clans = plugin.clans();
        Clan own = clans.clanOf(viewer.getUniqueId());
        if (own == null) {
            return;
        }
        set(50, items().button("declare"), click -> new ClanPickerMenu(plugin, viewer, 0).open());
        row(10, clans.resolve(own.allies()), "ally", target -> new ConfirmMenu(plugin, viewer,
                Messages.apply(clans.msg().raw("action-unally"), "clan", target.name()), () -> {
            clans.unally(viewer, target);
            open();
        }, this::open).open());
        row(19, clans.resolve(own.enemies()), "enemy", target -> {
            clans.unenemy(viewer, target);
            open();
        });
        List<Clan> requests = clans.allyRequestsTo(own);
        int[] slots = {28, 29, 30, 31, 32, 33, 34};
        for (int i = 0; i < requests.size() && i < slots.length; i++) {
            Clan target = requests.get(i);
            set(slots[i], items().button("ally-request", clans.placeholders(target, null)), click -> {
                if (click.isLeftClick()) {
                    clans.ally(viewer, target);
                }
                open();
            });
        }
        if (own.allies().isEmpty() && own.enemies().isEmpty() && requests.isEmpty()) {
            set(22, items().button("relations-empty"), null);
        }
    }

    /** Up to 7 clans in a row starting at {@code first}. */
    private void row(int first, List<Clan> list, String key, java.util.function.Consumer<Clan> onClick) {
        for (int i = 0; i < list.size() && i < 7; i++) {
            Clan target = list.get(i);
            set(first + i, items().button(key, plugin.clans().placeholders(target, null)), click -> onClick.accept(target));
        }
    }
}
