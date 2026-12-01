package dev.privalo.pvp.command;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.gui.ConfirmMenu;
import dev.privalo.pvp.clan.gui.InvitesMenu;
import dev.privalo.pvp.clan.gui.MainMenu;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /clan (opens the GUI) · create · gui · invite · accept · deny · kick · leave · promote · demote · leader
 * · info · chat · top · ff · disband
 */
public final class ClanCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("create", "gui", "invite", "accept", "deny", "kick", "leave",
            "promote", "demote", "leader", "info", "chat", "top", "ff", "disband", "help");
    private final RadiantPvP plugin;

    public ClanCommand(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        ClanManager clans = plugin.clans();
        if (!sender.hasPermission("radiantpvp.clan")) {
            plugin.msg().send(sender, "no-permission");
            return true;
        }
        if (!clans.enabled()) {
            clans.msg().send(sender, "disabled");
            return true;
        }
        String sub = args.length == 0 ? "gui" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("top")) {
            clans.sendTop(sender, ClanManager.Sort.parse(args.length > 1 ? args[1] : null));
            return true;
        }
        if (sub.equals("info") && args.length > 1) {
            Clan clan = clans.byName(args[1]);
            if (clan == null) {
                clans.msg().send(sender, "unknown-clan", "clan", Text.escape(args[1]));
            } else {
                clans.sendInfo(sender, clan);
            }
            return true;
        }
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return true;
        }
        switch (sub) {
            case "gui", "menu" -> new MainMenu(plugin, player).open();
            case "create" -> {
                if (args.length < 3) {
                    clans.msg().sendPlain(player, "usage");
                } else {
                    clans.create(player, args[1], args[2]);
                }
            }
            case "invite" -> {
                Player target = online(player, args);
                if (target != null) {
                    clans.invite(player, target);
                }
            }
            case "accept" -> {
                if (args.length < 2 && clans.invitesOf(player.getUniqueId()).size() > 1) {
                    new InvitesMenu(plugin, player).open();
                } else {
                    clans.accept(player, args.length > 1 ? args[1] : null);
                }
            }
            case "deny" -> {
                if (args.length < 2 && clans.invitesOf(player.getUniqueId()).size() > 1) {
                    new InvitesMenu(plugin, player).open();
                } else {
                    clans.deny(player, args.length > 1 ? args[1] : null);
                }
            }
            case "kick" -> {
                Clan.Member member = member(player, args);
                if (member != null) {
                    clans.kick(player, member.uuid());
                }
            }
            case "leave" -> clans.leave(player);
            case "promote" -> {
                Clan.Member member = member(player, args);
                if (member != null) {
                    clans.promote(player, member.uuid());
                }
            }
            case "demote" -> {
                Clan.Member member = member(player, args);
                if (member != null) {
                    clans.demote(player, member.uuid());
                }
            }
            case "leader" -> {
                Clan.Member member = member(player, args);
                if (member != null) {
                    clans.transferLeader(player, member.uuid());
                }
            }
            case "info" -> {
                Clan clan = clans.clanOf(player.getUniqueId());
                if (clan == null) {
                    clans.msg().send(player, "no-clan");
                } else {
                    clans.sendInfo(player, clan);
                }
            }
            case "chat" -> {
                if (args.length > 1) {
                    clans.chat(player, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
                } else {
                    clans.toggleChat(player);
                }
            }
            case "ff" -> clans.toggleFriendlyFire(player);
            case "disband" -> {
                if (clans.clanOf(player.getUniqueId()) == null) {
                    clans.msg().send(player, "no-clan");
                    return true;
                }
                new ConfirmMenu(plugin, player, clans.msg().raw("action-disband"), () -> {
                    player.closeInventory();
                    clans.disband(player);
                }, player::closeInventory).open();
            }
            default -> clans.msg().sendPlain(player, "usage");
        }
        return true;
    }

    private Player online(Player sender, String[] args) {
        if (args.length < 2) {
            plugin.clans().msg().sendPlain(sender, "usage");
            return null;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.msg().send(sender, "player-not-found", "player", Text.escape(args[1]));
        }
        return target;
    }

    /** Member of the sender's clan by name (works for offline members too). */
    private Clan.Member member(Player sender, String[] args) {
        ClanManager clans = plugin.clans();
        if (args.length < 2) {
            clans.msg().sendPlain(sender, "usage");
            return null;
        }
        Clan clan = clans.clanOf(sender.getUniqueId());
        if (clan == null) {
            clans.msg().send(sender, "no-clan");
            return null;
        }
        for (Clan.Member member : clan.members()) {
            if (member.name().equalsIgnoreCase(args[1])) {
                return member;
            }
        }
        clans.msg().send(sender, "not-member", "player", Text.escape(args[1]));
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        ClanManager clans = plugin.clans();
        if (args.length == 1) {
            options.addAll(SUBS);
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "invite" -> Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
                case "kick", "promote", "demote", "leader" -> {
                    Clan clan = sender instanceof Player p ? clans.clanOf(p.getUniqueId()) : null;
                    if (clan != null) {
                        clan.members().forEach(m -> options.add(m.name()));
                    }
                }
                case "accept", "deny" -> {
                    if (sender instanceof Player p) {
                        for (ClanManager.Invite invite : clans.invitesOf(p.getUniqueId())) {
                            Clan clan = clans.clan(invite.clanId());
                            if (clan != null) {
                                options.add(clan.name());
                            }
                        }
                    }
                }
                case "info" -> clans.all().forEach(c -> options.add(c.name()));
                case "top" -> options.addAll(List.of("elo", "wins", "kills"));
                default -> options.clear();
            }
        }
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(last));
        return options;
    }
}
