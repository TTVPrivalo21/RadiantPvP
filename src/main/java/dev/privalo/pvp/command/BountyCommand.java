package dev.privalo.pvp.command;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.stats.PlayerStats;
import dev.privalo.pvp.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /bounty &lt;player&gt; &lt;amount&gt; · /bounty check &lt;player&gt; · /bounty list */
public final class BountyCommand implements TabExecutor {

    private final RadiantPvP plugin;

    public BountyCommand(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("radiantpvp.bounty")) {
            plugin.msg().send(sender, "no-permission");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            list(sender);
            return true;
        }
        if (args[0].equalsIgnoreCase("check")) {
            if (args.length < 2) {
                plugin.msg().send(sender, "bounty-usage");
                return true;
            }
            plugin.stats().lookup(args[1], stats -> {
                if (stats == null) {
                    plugin.msg().send(sender, "player-not-found", "player", Text.escape(args[1]));
                } else {
                    plugin.msg().send(sender, "bounty-check", "player", stats.name(), "amount", plugin.currency().format(stats.bounty()));
                }
            });
            return true;
        }
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return true;
        }
        if (args.length < 2) {
            plugin.msg().send(sender, "bounty-usage");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            plugin.msg().send(sender, "player-not-found", "player", Text.escape(args[0]));
            return true;
        }
        double amount;
        try {
            amount = Double.parseDouble(args[1]);
        } catch (NumberFormatException ex) {
            plugin.msg().send(sender, "invalid-number", "value", Text.escape(args[1]));
            return true;
        }
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0) {
            plugin.msg().send(sender, "invalid-number", "value", Text.escape(args[1]));
            return true;
        }
        plugin.streaks().placeBounty(player, target, amount);
        return true;
    }

    private void list(CommandSender sender) {
        List<PlayerStats> bounties = plugin.streaks().activeBounties();
        if (bounties.isEmpty()) {
            plugin.msg().send(sender, "bounty-list-empty");
            return;
        }
        plugin.msg().sendPlain(sender, "bounty-list-header");
        for (PlayerStats stats : bounties) {
            plugin.msg().sendPlain(sender, "bounty-list-line", "player", stats.name(), "amount", plugin.currency().format(stats.bounty()));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.add("list");
            options.add("check");
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("check")) {
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
        } else if (args.length == 2) {
            options.addAll(List.of("100", "250", "500", "1000"));
        }
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(last));
        return options;
    }
}
