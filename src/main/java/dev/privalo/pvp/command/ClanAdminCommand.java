package dev.privalo.pvp.command;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanFlag;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.gui.FlagsMenu;
import dev.privalo.pvp.clan.gui.admin.AdminClanMenu;
import dev.privalo.pvp.clan.gui.admin.ClanListMenu;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /clan admin [list|info|gui|disband|setleader|kick|addmember|bank|slots|chest|level|flags] — any clan on the
 * server, including offline members (radiantpvp.admin).
 */
final class ClanAdminCommand {

    private static final List<String> SUBS = List.of("list", "info", "gui", "disband", "setleader", "kick", "addmember",
            "bank", "slots", "chest", "level", "flags");

    private final RadiantPvP plugin;

    ClanAdminCommand(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    private ClanManager clans() {
        return plugin.clans();
    }

    void execute(CommandSender sender, String[] args) {
        if (!sender.hasPermission("radiantpvp.admin")) {
            plugin.msg().send(sender, "no-permission");
            return;
        }
        if (args.length == 0) {
            if (sender instanceof Player player) {
                new ClanListMenu(plugin, player, 0).open();
            } else {
                list(sender);
            }
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) {
            list(sender);
            return;
        }
        if (!SUBS.contains(sub) || args.length < 2) {
            clans().msg().sendPlain(sender, "admin-usage");
            return;
        }
        Clan clan = clans().byName(args[1]);
        if (clan == null) {
            clans().msg().send(sender, "unknown-clan", "clan", Text.escape(args[1]));
            return;
        }
        switch (sub) {
            case "info" -> clans().sendInfo(sender, clan);
            case "gui" -> {
                if (sender instanceof Player player) {
                    new AdminClanMenu(plugin, player, clan.id()).open();
                } else {
                    plugin.msg().send(sender, "players-only");
                }
            }
            case "disband" -> clans().adminDisband(sender, clan);
            case "setleader", "kick" -> {
                Clan.Member member = args.length > 2 ? clan.byName(args[2]) : null;
                if (member == null) {
                    clans().msg().send(sender, "not-member", "player", args.length > 2 ? Text.escape(args[2]) : "?");
                } else if (sub.equals("kick")) {
                    clans().adminKick(sender, clan, member);
                } else {
                    clans().adminSetLeader(sender, clan, member);
                }
            }
            case "addmember" -> addMember(sender, clan, args);
            case "bank" -> bank(sender, clan, args);
            case "slots" -> upgrade(sender, clan, ClanManager.Upgrade.SLOTS, args);
            case "level" -> upgrade(sender, clan, ClanManager.Upgrade.LEVEL, args);
            case "chest" -> {
                if (args.length < 3) {
                    if (sender instanceof Player player) {
                        clans().chests().open(player, clan);
                    } else {
                        plugin.msg().send(sender, "players-only");
                    }
                } else {
                    upgrade(sender, clan, ClanManager.Upgrade.CHEST, args);
                }
            }
            default -> flags(sender, clan, args);
        }
    }

    private void list(CommandSender sender) {
        List<Clan> list = clans().top(ClanManager.Sort.ELO, Integer.MAX_VALUE);
        clans().msg().sendPlain(sender, "admin-list-header", "count", String.valueOf(list.size()));
        for (Clan clan : list) {
            Clan.Member leader = clan.leader();
            clans().msg().sendPlain(sender, "admin-list-line", "clan", clan.name(), "tag", clan.tag(),
                    "members", String.valueOf(clan.size()), "leader", leader == null ? "-" : leader.name(),
                    "bank", clans().format(clan.bank()), "level", String.valueOf(clan.level()));
        }
    }

    private void addMember(CommandSender sender, Clan clan, String[] args) {
        if (args.length < 3) {
            clans().msg().sendPlain(sender, "admin-usage");
            return;
        }
        Player online = Bukkit.getPlayerExact(args[2]);
        OfflinePlayer target = online != null ? online : Bukkit.getOfflinePlayerIfCached(args[2]);
        if (target == null || target.getName() == null) {
            clans().msg().send(sender, "admin-player-unknown", "player", Text.escape(args[2]));
            return;
        }
        clans().adminAddMember(sender, clan, target.getUniqueId(), target.getName());
    }

    private void bank(CommandSender sender, Clan clan, String[] args) {
        if (args.length < 4) {
            clans().msg().send(sender, "bank-balance", "bank", clans().format(clan.bank()));
            return;
        }
        String mode = args[2].toLowerCase(Locale.ROOT);
        Double amount = number(sender, args[3]);
        if (amount == null) {
            return;
        }
        if (!List.of("set", "add", "take").contains(mode)) {
            clans().msg().sendPlain(sender, "admin-usage");
            return;
        }
        clans().adminBank(sender, clan, mode, amount);
    }

    private void upgrade(CommandSender sender, Clan clan, ClanManager.Upgrade upgrade, String[] args) {
        if (args.length < 3) {
            clans().msg().send(sender, "admin-upgrade-set", "clan", clan.name(), "upgrade", clans().upgradeName(upgrade),
                    "level", String.valueOf(clans().upgradeLevel(clan, upgrade)));
            return;
        }
        Double level = number(sender, args[2]);
        if (level != null) {
            clans().adminUpgrade(sender, clan, upgrade, level.intValue());
        }
    }

    private void flags(CommandSender sender, Clan clan, String[] args) {
        if (args.length < 3) {
            if (sender instanceof Player player) {
                new FlagsMenu(plugin, player, clan.id(), true).open();
            } else {
                clans().msg().send(sender, "flag-unknown", "flags", ClanCommand.flagList());
            }
            return;
        }
        ClanFlag flag = ClanFlag.parse(args[2]);
        if (flag == null) {
            clans().msg().send(sender, "flag-unknown", "flags", ClanCommand.flagList());
            return;
        }
        boolean value = args.length > 3 ? args[3].equalsIgnoreCase("on") || args[3].equalsIgnoreCase("true")
                : !clan.flag(flag);
        clans().setFlag(clan, flag, value, sender.getName());
        clans().msg().send(sender, "admin-flag-set", "clan", clan.name(), "flag", clans().flagName(flag), "state", clans().word(value));
    }

    private Double number(CommandSender sender, String raw) {
        try {
            double value = Double.parseDouble(raw);
            if (value < 0 || Double.isNaN(value) || Double.isInfinite(value)) {
                throw new NumberFormatException(raw);
            }
            return value;
        } catch (NumberFormatException ex) {
            plugin.msg().send(sender, "invalid-number", "value", Text.escape(raw));
            return null;
        }
    }

    List<String> complete(CommandSender sender, String[] args) {
        List<String> options = new ArrayList<>();
        if (!sender.hasPermission("radiantpvp.admin")) {
            return options;
        }
        if (args.length == 1) {
            options.addAll(SUBS);
        } else if (args.length == 2 && !args[0].equalsIgnoreCase("list")) {
            clans().all().forEach(c -> options.add(c.name()));
        } else if (args.length == 3) {
            Clan clan = clans().byName(args[1]);
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "setleader", "kick" -> {
                    if (clan != null) {
                        clan.members().forEach(m -> options.add(m.name()));
                    }
                }
                case "addmember" -> Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
                case "bank" -> options.addAll(List.of("set", "add", "take"));
                case "flags" -> {
                    for (ClanFlag flag : ClanFlag.values()) {
                        options.add(flag.key());
                    }
                }
                case "slots", "chest", "level" -> options.addAll(List.of("0", "1", "2", "3", "4", "5"));
                default -> options.clear();
            }
        } else if (args.length == 4 && args[0].equalsIgnoreCase("flags")) {
            options.addAll(List.of("on", "off"));
        }
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(last));
        return options;
    }
}
