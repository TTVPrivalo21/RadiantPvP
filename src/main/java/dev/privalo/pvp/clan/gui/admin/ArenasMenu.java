package dev.privalo.pvp.clan.gui.admin;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.gui.ConfirmMenu;
import dev.privalo.pvp.clan.gui.Menu;
import dev.privalo.pvp.util.Messages;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** Duel arenas: left click teleports to the first spawn, right click deletes the arena (confirmed). */
public final class ArenasMenu extends Menu {

    private final int page;

    public ArenasMenu(RadiantPvP plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = page;
    }

    @Override
    protected String title() {
        return items().title("admin-arenas");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        set(49, items().button("back"), click -> new PvpAdminMenu(plugin, viewer).open());
        List<String> arenas = plugin.duels().arenaKeys();
        if (arenas.isEmpty()) {
            set(22, items().button("admin-empty"), null);
            return;
        }
        paged(arenas, page, arena -> items().button("admin-arena", "name", arena), arena -> click -> {
            if (!viewer.hasPermission("radiantpvp.admin")) {
                close();
                return;
            }
            if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                new ConfirmMenu(plugin, viewer, Messages.apply(plugin.clans().msg().raw("action-delete"), "name", arena), () -> {
                    int result = plugin.duels().deleteArena(arena);
                    plugin.msg().send(viewer, result == 0 ? "arena-deleted" : result == 1 ? "arena-unknown" : "arena-in-use",
                            "arena", arena);
                    open();
                }, this::open).open();
                return;
            }
            Location spawn = plugin.duels().arenaSpawn(arena);
            if (spawn == null) {
                plugin.msg().send(viewer, "arena-unknown", "arena", arena);
                return;
            }
            close();
            viewer.teleportAsync(spawn);
        }, next -> new ArenasMenu(plugin, viewer, next).open());
    }
}
