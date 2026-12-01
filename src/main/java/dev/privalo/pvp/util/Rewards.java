package dev.privalo.pvp.util;

import dev.privalo.pvp.RadiantPvP;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;

/** Applies a "rewards" section: points, money (Vault), effects and console commands. */
public final class Rewards {

    private Rewards() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    public static void give(RadiantPvP plugin, Player player, ConfigurationSection rewards) {
        if (rewards == null || player == null) {
            return;
        }
        double points = rewards.getDouble("points", 0);
        if (points > 0) {
            plugin.stats().get(player).addPoints(points);
        }
        double money = rewards.getDouble("money", 0);
        if (money > 0 && plugin.currency().vault()) {
            plugin.currency().giveMoney(player, money);
            plugin.msg().send(player, "reward-received", "amount", plugin.currency().format(money));
        } else if (points > 0) {
            plugin.msg().send(player, "reward-received", "amount", Text.number(points) + " pts");
        }
        for (String spec : rewards.getStringList("effects")) {
            PotionEffect effect = Fx.effect(spec);
            if (effect == null) {
                plugin.getLogger().warning("Efecto inválido en recompensas: '" + spec + "' (formato efecto:nivel:segundos).");
                continue;
            }
            player.addPotionEffect(effect);
        }
        for (String command : rewards.getStringList("commands")) {
            String line = command.replace("%player%", player.getName()).replace("%uuid%", player.getUniqueId().toString());
            if (line.startsWith("/")) {
                line = line.substring(1);
            }
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line);
        }
    }
}
