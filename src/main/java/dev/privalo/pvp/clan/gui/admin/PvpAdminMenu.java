package dev.privalo.pvp.clan.gui.admin;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.gui.Menu;
import dev.privalo.pvp.util.Text;
import org.bukkit.entity.Player;

/**
 * /pvp admin: KOTH (start random / stop / per hill), Supply Drop (start / stop), safe zones, duel arenas,
 * clan administration and YAML reload. Every action re-checks radiantpvp.admin.
 */
public final class PvpAdminMenu extends Menu {

    public PvpAdminMenu(RadiantPvP plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return items().title("pvp-admin");
    }

    @Override
    protected int rows() {
        return 5;
    }

    private boolean allowed() {
        if (!viewer.hasPermission("radiantpvp.admin")) {
            plugin.msg().send(viewer, "no-permission");
            close();
            return false;
        }
        return true;
    }

    @Override
    protected void build() {
        String kothState = plugin.koth().active() ? plugin.koth().activeName() : "-";
        String dropState = plugin.clans().word(plugin.drops().active());
        set(10, items().button("admin-koth-start", "active", kothState), click -> {
            if (allowed()) {
                String error = plugin.koth().start(null);
                if (error != null) {
                    plugin.msg().send(viewer, error, "hill", "");
                }
                open();
            }
        });
        set(11, items().button("admin-koth-stop", "active", kothState), click -> {
            if (allowed()) {
                if (plugin.koth().active()) {
                    plugin.koth().stop(true);
                } else {
                    plugin.msg().send(viewer, "koth-none");
                }
                open();
            }
        });
        set(12, items().button("admin-hills", "count", String.valueOf(plugin.koth().names().size())), click -> {
            if (allowed()) {
                new HillsMenu(plugin, viewer, 0).open();
            }
        });
        set(14, items().button("admin-drop-start", "active", dropState), click -> {
            if (allowed()) {
                String error = plugin.drops().start(null);
                if (error != null) {
                    plugin.msg().send(viewer, error);
                }
                open();
            }
        });
        set(15, items().button("admin-drop-here", "active", dropState), click -> {
            if (allowed()) {
                String error = plugin.drops().start(viewer.getLocation());
                if (error != null) {
                    plugin.msg().send(viewer, error);
                }
                open();
            }
        });
        set(16, items().button("admin-drop-stop", "active", dropState), click -> {
            if (allowed()) {
                if (plugin.drops().active()) {
                    plugin.drops().stop(true);
                } else {
                    plugin.msg().send(viewer, "drop-none");
                }
                open();
            }
        });
        set(28, items().button("admin-safezones", "count", String.valueOf(plugin.safezones().names().size())), click -> {
            if (allowed()) {
                new SafezonesMenu(plugin, viewer, 0).open();
            }
        });
        set(30, items().button("admin-arenas", "count", String.valueOf(plugin.duels().arenaKeys().size())), click -> {
            if (allowed()) {
                new ArenasMenu(plugin, viewer, 0).open();
            }
        });
        set(32, items().button("admin-clans", "count", String.valueOf(plugin.clans().all().size())), click -> {
            if (allowed()) {
                new ClanListMenu(plugin, viewer, 0).open();
            }
        });
        set(34, items().button("admin-reload"), click -> {
            if (allowed()) {
                long ms = plugin.reloadAll();
                plugin.msg().send(viewer, "reloaded", "ms", String.valueOf(ms));
                open();
            }
        });
        set(40, items().button("close"), click -> close());
        set(4, items().button("admin-status", "koth", kothState, "drop", dropState,
                "next_koth", next(plugin.scheduler().nextKoth()), "next_drop", next(plugin.scheduler().nextDrop())), null);
    }

    private static String next(long seconds) {
        return seconds < 0 ? "-" : Text.time(seconds);
    }
}
