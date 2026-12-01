package dev.privalo.pvp.command;

import dev.privalo.pvp.RadiantPvP;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /c &lt;message&gt; sends to the clan; /c alone toggles clan chat mode. */
public final class ClanChatCommand implements TabExecutor {

    private final RadiantPvP plugin;

    public ClanChatCommand(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return true;
        }
        if (!player.hasPermission("radiantpvp.clan")) {
            plugin.msg().send(player, "no-permission");
            return true;
        }
        if (!plugin.clans().enabled()) {
            plugin.clans().msg().send(player, "disabled");
            return true;
        }
        if (args.length == 0) {
            plugin.clans().toggleChat(player);
        } else {
            plugin.clans().chat(player, String.join(" ", args));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
