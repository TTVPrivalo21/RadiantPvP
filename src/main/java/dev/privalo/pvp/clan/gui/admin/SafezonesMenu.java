package dev.privalo.pvp.clan.gui.admin;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.gui.ConfirmMenu;
import dev.privalo.pvp.clan.gui.Menu;
import dev.privalo.pvp.util.Messages;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** Safe zones: left click teleports to the centre, right click deletes the zone (confirmed). */
public final class SafezonesMenu extends Menu {

    private final int page;

    public SafezonesMenu(RadiantPvP plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = page;
    }

    @Override
    protected String title() {
        return items().title("admin-safezones");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        set(49, items().button("back"), click -> new PvpAdminMenu(plugin, viewer).open());
        List<String> zones = plugin.safezones().names();
        if (zones.isEmpty()) {
            set(22, items().button("admin-empty"), null);
            return;
        }
        paged(zones, page, zone -> items().button("admin-safezone", "name", zone), zone -> click -> {
            if (!viewer.hasPermission("radiantpvp.admin")) {
                close();
                return;
            }
            if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                new ConfirmMenu(plugin, viewer, Messages.apply(plugin.clans().msg().raw("action-delete"), "name", zone), () -> {
                    plugin.safezones().delete(zone);
                    plugin.msg().send(viewer, "safezone-deleted", "zone", zone);
                    open();
                }, this::open).open();
                return;
            }
            Location target = plugin.safezones().teleportTarget(zone);
            if (target == null) {
                plugin.msg().send(viewer, "safezone-unknown", "zone", zone);
                return;
            }
            close();
            viewer.teleportAsync(target);
        }, next -> new SafezonesMenu(plugin, viewer, next).open());
    }
}
