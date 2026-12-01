package dev.privalo.pvp.command;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.stats.TopStat;
import dev.privalo.pvp.util.Locs;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /pvp help|hud|stats|top|koth|drop|safezone|arena|reload|version */
public final class PvpCommand implements TabExecutor {

    private static final List<String> USER = List.of("help", "hud", "stats", "top");
    private static final List<String> ADMIN = List.of("admin", "koth", "drop", "safezone", "arena", "reload", "version");
    private static final int TOP_SIZE = 10;

    private final RadiantPvP plugin;

    public PvpCommand(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("radiantpvp.use")) {
            plugin.msg().send(sender, "no-permission");
            return true;
        }
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (ADMIN.contains(sub) && !sender.hasPermission("radiantpvp.admin")) {
            plugin.msg().send(sender, "no-permission");
            return true;
        }
        switch (sub) {
            case "admin" -> {
                Player player = player(sender);
                if (player != null) {
                    new dev.privalo.pvp.clan.gui.admin.PvpAdminMenu(plugin, player).open();
                }
            }
            case "hud" -> hud(sender);
            case "stats" -> stats(sender, args);
            case "top" -> top(sender, args);
            case "koth" -> koth(sender, args);
            case "drop" -> drop(sender, args);
            case "safezone" -> safezone(sender, args);
            case "arena" -> arena(sender, args);
            case "reload" -> plugin.msg().send(sender, "reloaded", "ms", String.valueOf(plugin.reloadAll()));
            case "version" -> plugin.msg().send(sender, "version", "version", plugin.getPluginMeta().getVersion(),
                    "storage", plugin.stats().storageName(), "currency", plugin.currency().name());
            default -> {
                plugin.msg().sendPlain(sender, "help");
                if (sender.hasPermission("radiantpvp.admin")) {
                    plugin.msg().sendPlain(sender, "help-admin");
                }
            }
        }
        return true;
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        plugin.msg().send(sender, "players-only");
        return null;
    }

    private void hud(CommandSender sender) {
        Player player = player(sender);
        if (player != null) {
            plugin.msg().send(player, plugin.hud().toggle(player) ? "hud-on" : "hud-off");
        }
    }

    private void stats(CommandSender sender, String[] args) {
        String name;
        if (args.length > 1) {
            name = args[1];
        } else if (sender instanceof Player player) {
            name = player.getName();
        } else {
            plugin.msg().send(sender, "players-only");
            return;
        }
        if (Bukkit.getPlayerExact(name) == null) {
            plugin.msg().send(sender, "stats-loading", "player", Text.escape(name));
        }
        plugin.stats().lookup(name, stats -> {
            if (stats == null) {
                plugin.msg().send(sender, "player-not-found", "player", Text.escape(name));
                return;
            }
            plugin.msg().sendPlain(sender, "stats", statsPlaceholders(stats));
            dev.privalo.pvp.clan.Clan clan = plugin.clans().clanOf(stats.uuid());
            if (clan == null) {
                plugin.clans().msg().sendPlain(sender, "stats-no-clan");
            } else {
                plugin.clans().msg().sendPlain(sender, "stats-clan", "clan", clan.name(), "tag", clan.tag(),
                        "role", plugin.clans().roleName(clan.member(stats.uuid()).role()));
            }
        });
    }

    private String[] statsPlaceholders(PlayerStats s) {
        return new String[]{"player", s.name(), "kills", String.valueOf(s.kills()), "deaths", String.valueOf(s.deaths()),
                "kd", String.format(Locale.ROOT, "%.2f", s.kd()), "streak", String.valueOf(s.streak()),
                "best_streak", String.valueOf(s.bestStreak()), "duel_wins", String.valueOf(s.duelWins()),
                "duel_losses", String.valueOf(s.duelLosses()), "elo", String.valueOf(s.elo()),
                "points", Text.number(s.points()), "bounty", plugin.currency().format(s.bounty())};
    }

    private void top(CommandSender sender, String[] args) {
        if (args.length > 1 && (args[1].equalsIgnoreCase("clans") || args[1].equalsIgnoreCase("clanes"))) {
            plugin.clans().sendTop(sender, dev.privalo.pvp.clan.ClanManager.Sort.parse(args.length > 2 ? args[2] : null));
            return;
        }
        TopStat stat = TopStat.parse(args.length > 1 ? args[1] : "kills");
        if (stat == null) {
            plugin.msg().send(sender, "top-invalid");
            return;
        }
        plugin.stats().top(stat, TOP_SIZE, list -> {
            if (list.isEmpty()) {
                plugin.msg().send(sender, "top-empty");
                return;
            }
            plugin.msg().sendPlain(sender, "top-header", "stat", stat.label(), "count", String.valueOf(list.size()));
            int rank = 1;
            for (PlayerStats stats : list) {
                plugin.msg().sendPlain(sender, "top-line", "rank", String.valueOf(rank++), "player", stats.name(),
                        "value", stat.value(stats));
            }
        });
    }

    private void koth(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "start" -> {
                String error = plugin.koth().start(args.length > 2 ? args[2] : null);
                if (error != null) {
                    plugin.msg().send(sender, error, "hill", args.length > 2 ? Text.escape(args[2]) : "");
                }
            }
            case "stop" -> {
                if (!plugin.koth().active()) {
                    plugin.msg().send(sender, "koth-none");
                } else {
                    plugin.koth().stop(true);
                }
            }
            case "create" -> {
                Player player = player(sender);
                if (player == null) {
                    return;
                }
                if (args.length < 3) {
                    plugin.msg().send(sender, "koth-usage");
                    return;
                }
                double radius = 5;
                if (args.length > 3) {
                    Double parsed = number(sender, args[3]);
                    if (parsed == null) {
                        return;
                    }
                    radius = Math.max(1, parsed);
                }
                plugin.koth().create(args[2], player.getLocation(), radius);
                plugin.msg().send(sender, "koth-created", "hill", Text.escape(args[2]), "radius", Text.number(radius));
            }
            case "delete" -> {
                if (args.length < 3) {
                    plugin.msg().send(sender, "koth-usage");
                } else if (plugin.koth().delete(args[2])) {
                    plugin.msg().send(sender, "koth-deleted", "hill", Text.escape(args[2]));
                } else {
                    plugin.msg().send(sender, "koth-unknown", "hill", Text.escape(args[2]));
                }
            }
            case "list" -> {
                long next = plugin.scheduler().nextKoth();
                String active = plugin.koth().active() ? plugin.koth().activeName()
                        : next < 0 ? "-" : "próximo en " + Text.time(next);
                plugin.msg().send(sender, "koth-list", "hills", names(plugin.koth().names()), "active", active);
            }
            default -> plugin.msg().send(sender, "koth-usage");
        }
    }

    private void drop(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "start" -> {
                Location forced = null;
                if (args.length > 2 && args[2].equalsIgnoreCase("here")) {
                    Player player = player(sender);
                    if (player == null) {
                        return;
                    }
                    forced = player.getLocation();
                }
                String error = plugin.drops().start(forced);
                if (error != null) {
                    plugin.msg().send(sender, error);
                }
            }
            case "stop" -> {
                if (!plugin.drops().active()) {
                    plugin.msg().send(sender, "drop-none");
                } else {
                    plugin.drops().stop(true);
                }
            }
            case "addloc" -> {
                Player player = player(sender);
                if (player != null) {
                    plugin.msg().send(sender, "drop-loc-added", "index", String.valueOf(plugin.drops().addLocation(player.getLocation())));
                }
            }
            case "clearlocs" -> {
                plugin.drops().clearLocations();
                plugin.msg().send(sender, "drop-locs-cleared");
            }
            case "list" -> {
                long next = plugin.scheduler().nextDrop();
                String active = plugin.drops().active() ? "sí" : next < 0 ? "-" : "próximo en " + Text.time(next);
                plugin.msg().send(sender, "drop-list", "count", String.valueOf(plugin.drops().locationCount()), "active", active);
            }
            default -> plugin.msg().send(sender, "drop-usage");
        }
    }

    private void safezone(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "pos1", "pos2" -> {
                Player player = player(sender);
                if (player == null) {
                    return;
                }
                plugin.safezones().select(player, action.equals("pos1") ? 0 : 1);
                plugin.msg().send(sender, "safezone-pos", "pos", action, "location", Locs.pretty(player.getLocation()));
            }
            case "create" -> {
                Player player = player(sender);
                if (player == null) {
                    return;
                }
                if (args.length < 3 || !args[2].matches("[A-Za-z0-9_-]+")) {
                    plugin.msg().send(sender, "safezone-usage");
                } else if (plugin.safezones().create(player, args[2])) {
                    plugin.msg().send(sender, "safezone-created", "zone", args[2]);
                } else {
                    plugin.msg().send(sender, "safezone-need-pos");
                }
            }
            case "delete" -> {
                if (args.length < 3) {
                    plugin.msg().send(sender, "safezone-usage");
                } else if (plugin.safezones().delete(args[2])) {
                    plugin.msg().send(sender, "safezone-deleted", "zone", Text.escape(args[2]));
                } else {
                    plugin.msg().send(sender, "safezone-unknown", "zone", Text.escape(args[2]));
                }
            }
            case "list" -> plugin.msg().send(sender, "safezone-list", "zones", names(plugin.safezones().names()),
                    "worldguard", plugin.safezones().worldGuardLinked() ? "sí" : "no");
            default -> plugin.msg().send(sender, "safezone-usage");
        }
    }

    private void arena(CommandSender sender, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if (action.equals("list")) {
            plugin.msg().send(sender, "arena-list", "arenas", names(plugin.duels().arenaNames()));
            return;
        }
        if (args.length < 3 || !args[2].matches("[A-Za-z0-9_-]+")) {
            plugin.msg().send(sender, "arena-usage");
            return;
        }
        String name = args[2];
        switch (action) {
            case "create" -> plugin.msg().send(sender, plugin.duels().createArena(name) ? "arena-created" : "arena-exists", "arena", name);
            case "addspawn" -> {
                Player player = player(sender);
                if (player == null) {
                    return;
                }
                int index = plugin.duels().addSpawn(name, player.getLocation());
                if (index < 0) {
                    plugin.msg().send(sender, "arena-unknown", "arena", name);
                } else {
                    plugin.msg().send(sender, "arena-spawn-added", "arena", name, "index", String.valueOf(index));
                }
            }
            case "clearspawns" -> {
                int result = plugin.duels().clearSpawns(name);
                plugin.msg().send(sender, result == 0 ? "arena-spawns-cleared" : result == 1 ? "arena-unknown" : "arena-in-use", "arena", name);
            }
            case "delete" -> {
                int result = plugin.duels().deleteArena(name);
                plugin.msg().send(sender, result == 0 ? "arena-deleted" : result == 1 ? "arena-unknown" : "arena-in-use", "arena", name);
            }
            case "tp" -> {
                Player player = player(sender);
                if (player == null) {
                    return;
                }
                Location spawn = plugin.duels().arenaSpawn(name);
                if (spawn == null) {
                    plugin.msg().send(sender, "arena-unknown", "arena", name);
                } else {
                    player.teleport(spawn);
                }
            }
            default -> plugin.msg().send(sender, "arena-usage");
        }
    }

    private Double number(CommandSender sender, String raw) {
        try {
            double value = Double.parseDouble(raw);
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                throw new NumberFormatException(raw);
            }
            return value;
        } catch (NumberFormatException ex) {
            plugin.msg().send(sender, "invalid-number", "value", Text.escape(raw));
            return null;
        }
    }

    private static String names(List<String> names) {
        return names.isEmpty() ? "-" : String.join(", ", names);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        boolean admin = sender.hasPermission("radiantpvp.admin");
        if (args.length == 1) {
            options.addAll(USER);
            if (admin) {
                options.addAll(ADMIN);
            }
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "stats" -> Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
                case "top" -> {
                    for (TopStat stat : TopStat.values()) {
                        options.add(stat.id());
                    }
                    options.add("clans");
                }
                case "koth" -> {
                    if (admin) {
                        options.addAll(List.of("start", "stop", "list", "create", "delete"));
                    }
                }
                case "drop" -> {
                    if (admin) {
                        options.addAll(List.of("start", "stop", "addloc", "clearlocs", "list"));
                    }
                }
                case "safezone" -> {
                    if (admin) {
                        options.addAll(List.of("pos1", "pos2", "create", "delete", "list"));
                    }
                }
                case "arena" -> {
                    if (admin) {
                        options.addAll(List.of("create", "addspawn", "clearspawns", "delete", "tp", "list"));
                    }
                }
                default -> options.clear();
            }
        } else if (args.length == 3 && admin) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            String action = args[1].toLowerCase(Locale.ROOT);
            if (sub.equals("koth") && (action.equals("start") || action.equals("delete"))) {
                options.addAll(plugin.koth().names());
            } else if (sub.equals("drop") && action.equals("start")) {
                options.add("here");
            } else if (sub.equals("safezone") && action.equals("delete")) {
                options.addAll(plugin.safezones().names());
            } else if (sub.equals("arena") && !action.equals("create")) {
                options.addAll(plugin.duels().arenaKeys());
            }
        }
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(last));
        return options;
    }
}
