package dev.privalo.pvp.command;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.duel.DuelManager;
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
 * /duel &lt;player&gt; [kit] · /duel 2v2 &lt;ally&gt; &lt;rival1&gt; &lt;rival2&gt; [kit] · /duel ffa &lt;p1&gt; &lt;p2&gt; ... [kit]
 * · /duel accept|deny [id] · /duel cancel · /duel kits
 */
public final class DuelCommand implements TabExecutor {

    private final RadiantPvP plugin;

    public DuelCommand(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return true;
        }
        if (!player.hasPermission("radiantpvp.duel")) {
            plugin.msg().send(player, "no-permission");
            return true;
        }
        if (args.length == 0) {
            plugin.msg().send(player, "duel-usage");
            return true;
        }
        DuelManager duels = plugin.duels();
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "accept", "aceptar" -> duels.accept(player, id(args));
            case "deny", "rechazar" -> duels.deny(player, id(args));
            case "cancel", "cancelar" -> duels.cancel(player);
            case "kits" -> plugin.msg().send(player, "duel-kits", "kits", String.join(", ", duels.kitNames()));
            case "2v2" -> twoVsTwo(player, args);
            case "ffa" -> ffa(player, args);
            default -> oneVsOne(player, args);
        }
        return true;
    }

    private static Integer id(String[] args) {
        if (args.length < 2) {
            return null;
        }
        try {
            return Integer.parseInt(args[1]);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Player online(Player sender, String name) {
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) {
            plugin.msg().send(sender, "player-not-found", "player", Text.escape(name));
        }
        return target;
    }

    private void oneVsOne(Player sender, String[] args) {
        Player target = online(sender, args[0]);
        if (target == null) {
            return;
        }
        if (target.equals(sender)) {
            plugin.msg().send(sender, "duel-self");
            return;
        }
        String kit = args.length > 1 ? args[1] : null;
        plugin.duels().request(sender, DuelManager.Mode.ONE_V_ONE, List.of(List.of(sender), List.of(target)), kit);
    }

    private void twoVsTwo(Player sender, String[] args) {
        if (args.length < 4) {
            plugin.msg().send(sender, "duel-usage");
            return;
        }
        List<Player> players = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            Player player = online(sender, args[i]);
            if (player == null) {
                return;
            }
            players.add(player);
        }
        String kit = args.length > 4 ? args[4] : null;
        plugin.duels().request(sender, DuelManager.Mode.TWO_V_TWO,
                List.of(List.of(sender, players.get(0)), List.of(players.get(1), players.get(2))), kit);
    }

    private void ffa(Player sender, String[] args) {
        List<String> names = new ArrayList<>(Arrays.asList(args).subList(1, args.length));
        String kit = null;
        if (!names.isEmpty() && Bukkit.getPlayerExact(names.get(names.size() - 1)) == null
                && plugin.duels().isKit(names.get(names.size() - 1))) {
            kit = names.remove(names.size() - 1);
        }
        int max = Math.max(3, plugin.duelsConfig().getInt("ffa-max-players", 8));
        if (names.size() + 1 < 3 || names.size() + 1 > max) {
            plugin.msg().send(sender, "duel-ffa-size", "max", String.valueOf(max));
            return;
        }
        List<List<Player>> teams = new ArrayList<>();
        teams.add(List.of(sender));
        for (String name : names) {
            Player player = online(sender, name);
            if (player == null) {
                return;
            }
            teams.add(List.of(player));
        }
        plugin.duels().request(sender, DuelManager.Mode.FFA, teams, kit);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(List.of("accept", "deny", "cancel", "kits", "2v2", "ffa"));
            Bukkit.getOnlinePlayers().forEach(p -> {
                if (!p.equals(sender)) {
                    options.add(p.getName());
                }
            });
        } else {
            String first = args[0].toLowerCase(Locale.ROOT);
            boolean kitSlot = (args.length == 2 && !List.of("accept", "deny", "cancel", "kits", "2v2", "ffa").contains(first))
                    || (first.equals("2v2") && args.length == 5) || first.equals("ffa");
            boolean playerSlot = (first.equals("2v2") && args.length <= 4) || first.equals("ffa");
            if (kitSlot) {
                options.addAll(plugin.duels().kitNames());
            }
            if (playerSlot) {
                Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            }
        }
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(option -> !option.toLowerCase(Locale.ROOT).startsWith(last));
        return options;
    }
}
