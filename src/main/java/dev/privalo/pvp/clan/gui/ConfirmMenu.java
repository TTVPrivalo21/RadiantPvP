package dev.privalo.pvp.clan.gui;

import dev.privalo.pvp.RadiantPvP;
import org.bukkit.entity.Player;

/** Yes/no screen that guards destructive actions (leave, disband, kick, hand over leadership). */
public final class ConfirmMenu extends Menu {

    private final String action;
    private final Runnable onConfirm;
    private final Runnable onCancel;

    public ConfirmMenu(RadiantPvP plugin, Player viewer, String action, Runnable onConfirm, Runnable onCancel) {
        super(plugin, viewer);
        this.action = action;
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
    }

    @Override
    protected String title() {
        return items().title("confirm", "action", action);
    }

    @Override
    protected int rows() {
        return 3;
    }

    @Override
    protected void build() {
        set(11, items().button("confirm", "action", action), click -> onConfirm.run());
        set(15, items().button("cancel", "action", action), click -> onCancel.run());
    }
}
