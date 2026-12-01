package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/**
 * Bank and upgrades. Quick amounts: left click deposits, right click withdraws (rank from bank.withdraw-role).
 * Upgrade buttons buy the next level of member slots, chest rows or clan level with the bank.
 */
public final class UpgradesMenu extends Menu {

    private static final int[] AMOUNT_SLOTS = {11, 12, 13, 14, 15};

    public UpgradesMenu(RadiantPvP plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return items().title("upgrades");
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected void build() {
        set(40, items().button("back"), click -> new MainMenu(plugin, viewer).open());
        ClanManager clans = plugin.clans();
        Clan clan = clans.clanOf(viewer.getUniqueId());
        if (clan == null) {
            return;
        }
        set(4, items().button("bank", clans.placeholders(clan, viewer)), null);
        List<Double> amounts = plugin.clansConfig().getDoubleList("bank.quick-amounts");
        for (int i = 0; i < amounts.size() && i < AMOUNT_SLOTS.length; i++) {
            double amount = amounts.get(i);
            set(AMOUNT_SLOTS[i], items().button("bank-amount", "amount", clans.format(amount)), click -> {
                if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                    clans.withdraw(viewer, amount);
                } else {
                    clans.deposit(viewer, amount);
                }
                open();
            });
        }
        int slot = 29;
        for (ClanManager.Upgrade upgrade : ClanManager.Upgrade.values()) {
            double cost = clans.upgradeCost(clan, upgrade);
            int level = clans.upgradeLevel(clan, upgrade);
            String[] kv = {"upgrade", clans.upgradeName(upgrade), "level", String.valueOf(level),
                    "max", String.valueOf(clans.upgradeMax(upgrade)), "cost", cost < 0 ? "-" : clans.format(cost),
                    "bank", clans.format(clan.bank()), "effect", effect(clans, clan, upgrade)};
            set(slot, items().button(cost < 0 ? "upgrade-maxed" : "upgrade-" + upgrade.key(), kv), click -> {
                clans.upgrade(viewer, upgrade);
                open();
            });
            slot += 2;
        }
    }

    /** Current effect of an upgrade, shown in its lore. */
    private String effect(ClanManager clans, Clan clan, ClanManager.Upgrade upgrade) {
        return switch (upgrade) {
            case SLOTS -> clans.maxMembers(clan) + " " + clans.msg().raw("unit-members");
            case CHEST -> clans.chests().rows(clan) * 9 + " " + clans.msg().raw("unit-slots");
            case LEVEL -> clans.msg().raw("unit-level") + " " + clan.level();
        };
    }
}
