package dev.privalo.pvp.command;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.clan.Clan;
import dev.privalo.pvp.clan.ClanFlag;
import dev.privalo.pvp.clan.ClanManager;
import dev.privalo.pvp.clan.gui.ConfirmMenu;
import dev.privalo.pvp.clan.gui.FlagsMenu;
import dev.privalo.pvp.clan.gui.InvitesMenu;
import dev.privalo.pvp.clan.gui.MainMenu;
import dev.privalo.pvp.clan.gui.RelationsMenu;
import dev.privalo.pvp.clan.gui.RequestsMenu;
import dev.privalo.pvp.clan.gui.UpgradesMenu;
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
 * /clan (opens the GUI) and its quick sub-commands; /clan admin is delegated to {@link ClanAdminCommand}.
 */
public final class ClanCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("create", "gui", "invite", "accept", "deny", "join", "requests",
            "kick", "leave", "promote", "demote", "leader", "info", "chat", "top", "ff", "flags", "ally", "unally", "enemy",
            "unenemy", "relations", "sethome", "home", "chest", "deposit", "withdraw", "bank", "upgrades", "upgrade",
            "setbanner", "getbanner", "disband", "help");
    private static final List<String> CLAN_TARGET = List.of("info", "join", "ally", "unally", "enemy", "unenemy");

    private final RadiantPvP plugin;
    private final ClanAdminCommand admin;

    public ClanCommand(RadiantPvP plugin) {
        this.plugin = plugin;
        this.admin = new ClanAdminCommand(plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        ClanManager clans = plugin.clans();
        if (args.length > 0 && args[0].equalsIgnoreCase("admin")) {
            admin.execute(sender, Arrays.copyOfRange(args, 1, args.length));
            return true;
        }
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
            case "join" -> {
                if (args.length < 2) {
                    clans.msg().send(player, "join-hint");
                } else {
                    clans.requestJoin(player, args[1]);
                }
            }
            case "requests" -> {
                if (requireOwnClan(player) != null) {
                    new RequestsMenu(plugin, player).open();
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
                Clan clan = requireOwnClan(player);
                if (clan != null) {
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
            case "ff" -> clans.toggleFlag(player, ClanFlag.FRIENDLY_FIRE);
            case "flags" -> flags(player, args);
            case "ally", "unally", "enemy", "unenemy" -> relation(player, sub, args);
            case "relations" -> {
                if (requireOwnClan(player) != null) {
                    new RelationsMenu(plugin, player).open();
                }
            }
            case "sethome" -> clans.setHome(player);
            case "home" -> clans.home(player);
            case "chest" -> clans.openChest(player);
            case "deposit", "withdraw" -> {
                Double amount = amount(player, args);
                if (amount != null) {
                    if (sub.equals("deposit")) {
                        clans.deposit(player, amount);
                    } else {
                        clans.withdraw(player, amount);
                    }
                }
            }
            case "bank" -> {
                Clan clan = requireOwnClan(player);
                if (clan != null) {
                    clans.msg().send(player, "bank-balance", "bank", clans.format(clan.bank()));
                }
            }
            case "upgrades" -> {
                if (requireOwnClan(player) != null) {
                    new UpgradesMenu(plugin, player).open();
                }
            }
            case "upgrade" -> {
                ClanManager.Upgrade upgrade = args.length > 1 ? ClanManager.Upgrade.parse(args[1]) : null;
                if (upgrade == null) {
                    clans.msg().send(player, "upgrade-unknown");
                } else {
                    clans.upgrade(player, upgrade);
                }
            }
            case "setbanner" -> clans.setBanner(player);
            case "getbanner" -> clans.getBanner(player);
            case "disband" -> {
                if (requireOwnClan(player) == null) {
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

    private Clan requireOwnClan(Player player) {
        Clan clan = plugin.clans().clanOf(player.getUniqueId());
        if (clan == null) {
            plugin.clans().msg().send(player, "no-clan");
        }
        return clan;
    }

    /** /clan flags opens the GUI; /clan flags &lt;flag&gt; toggles it directly. */
    private void flags(Player player, String[] args) {
        Clan clan = requireOwnClan(player);
        if (clan == null) {
            return;
        }
        if (args.length < 2) {
            new FlagsMenu(plugin, player, clan.id(), false).open();
            return;
        }
        ClanFlag flag = ClanFlag.parse(args[1]);
        if (flag == null) {
            plugin.clans().msg().send(player, "flag-unknown", "flags", flagList());
        } else {
            plugin.clans().toggleFlag(player, flag);
        }
    }

    static String flagList() {
        List<String> keys = new ArrayList<>();
        for (ClanFlag flag : ClanFlag.values()) {
            keys.add(flag.key());
        }
        return String.join(", ", keys);
    }

    private void relation(Player player, String sub, String[] args) {
        ClanManager clans = plugin.clans();
        if (args.length < 2) {
            clans.msg().sendPlain(player, "usage");
            return;
        }
        Clan target = clans.byName(args[1]);
        if (target == null) {
            clans.msg().send(player, "unknown-clan", "clan", Text.escape(args[1]));
            return;
        }
        switch (sub) {
            case "ally" -> clans.ally(player, target);
            case "unally" -> clans.unally(player, target);
            case "enemy" -> clans.enemy(player, target);
            default -> clans.unenemy(player, target);
        }
    }

    private Double amount(Player player, String[] args) {
        if (args.length < 2) {
            plugin.clans().msg().send(player, "invalid-amount");
            return null;
        }
        try {
            double value = Double.parseDouble(args[1]);
            if (value <= 0 || Double.isNaN(value) || Double.isInfinite(value)) {
                throw new NumberFormatException(args[1]);
            }
            return value;
        } catch (NumberFormatException ex) {
            plugin.clans().msg().send(player, "invalid-amount");
            return null;
        }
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
        Clan clan = requireOwnClan(sender);
        if (clan == null) {
            return null;
        }
        Clan.Member member = clan.byName(args[1]);
        if (member == null) {
            clans.msg().send(sender, "not-member", "player", Text.escape(args[1]));
        }
        return member;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("admin")) {
            return admin.complete(sender, Arrays.copyOfRange(args, 1, args.length));
        }
        List<String> options = new ArrayList<>();
        ClanManager clans = plugin.clans();
        if (args.length == 1) {
            options.addAll(SUBS);
            if (sender.hasPermission("radiantpvp.admin")) {
                options.add("admin");
            }
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (CLAN_TARGET.contains(sub)) {
                clans.all().forEach(c -> options.add(c.name()));
            }
            switch (sub) {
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
                case "flags" -> {
                    for (ClanFlag flag : ClanFlag.values()) {
                        options.add(flag.key());
                    }
                }
                case "upgrade" -> {
                    for (ClanManager.Upgrade upgrade : ClanManager.Upgrade.values()) {
                        options.add(upgrade.key());
                    }
                }
                case "deposit", "withdraw" -> options.addAll(List.of("100", "1000", "10000"));
                case "top" -> options.addAll(List.of("elo", "wins", "kills"));
                default -> options.removeIf(option -> !CLAN_TARGET.contains(sub));
            }
        }
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(last));
        return options;
    }
}
