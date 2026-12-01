package dev.privalo.pvp.clan.gui.admin;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.gui.ConfirmMenu;
import dev.privalo.pvp.clan.gui.Menu;
import dev.privalo.pvp.util.Messages;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** KOTH hills: left click starts that hill, right click deletes it (confirmed). */
public final class HillsMenu extends Menu {

    private final int page;

    public HillsMenu(RadiantPvP plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = page;
    }

    @Override
    protected String title() {
        return items().title("admin-hills");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        set(49, items().button("back"), click -> new PvpAdminMenu(plugin, viewer).open());
        List<String> hills = plugin.koth().names();
        if (hills.isEmpty()) {
            set(22, items().button("admin-empty"), null);
            return;
        }
        paged(hills, page, hill -> items().button("admin-hill", "name", hill,
                "active", plugin.clans().word(plugin.koth().active() && plugin.koth().activeName().equalsIgnoreCase(hill))),
                hill -> click -> {
                    if (!viewer.hasPermission("radiantpvp.admin")) {
                        close();
                        return;
                    }
                    if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                        new ConfirmMenu(plugin, viewer, Messages.apply(plugin.clans().msg().raw("action-delete"), "name", hill), () -> {
                            plugin.koth().delete(hill);
                            plugin.msg().send(viewer, "koth-deleted", "hill", hill);
                            open();
                        }, this::open).open();
                        return;
                    }
                    String error = plugin.koth().start(hill);
                    if (error != null) {
                        plugin.msg().send(viewer, error, "hill", hill);
                    }
                    open();
                }, next -> new HillsMenu(plugin, viewer, next).open());
    }
}
