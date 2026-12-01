package dev.privalo.pvp.util;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.hook.VaultHook;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.UUID;

/** Money for rewards and bounties: Vault when available (currency: auto/vault), otherwise RadiantPvP points. */
public final class Currency {

    private final RadiantPvP plugin;
    private final VaultHook vault = new VaultHook();
    private boolean useVault;

    public Currency(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        String mode = plugin.getConfig().getString("currency", "auto").toLowerCase(Locale.ROOT);
        boolean linked = !mode.equals("points") && vault.setup(plugin.getLogger());
        if (mode.equals("vault") && !linked) {
            plugin.getLogger().warning("currency: vault pero Vault/economía no está disponible; se usan puntos.");
        }
        useVault = linked;
    }

    public boolean vault() {
        return useVault;
    }

    public String name() {
        return useVault ? "Vault" : "puntos";
    }

    public String format(double amount) {
        return useVault ? vault.format(amount) : Text.number(amount) + " pts";
    }

    /** Takes the amount from an online player; false when they cannot afford it. */
    public boolean take(Player player, double amount) {
        if (useVault) {
            return vault.withdraw(player, amount);
        }
        var stats = plugin.stats().get(player);
        if (stats.points() < amount) {
            return false;
        }
        stats.addPoints(-amount);
        return true;
    }

    /** Gives the amount to any player (offline too). */
    public void give(UUID uuid, String name, double amount) {
        if (amount <= 0) {
            return;
        }
        if (useVault) {
            OfflinePlayer target = Bukkit.getOfflinePlayer(uuid);
            vault.deposit(target, amount);
            return;
        }
        plugin.stats().modify(uuid, name, stats -> stats.addPoints(amount));
    }

    /** Vault money only ("money" reward keys); ignored when Vault is not linked. */
    public void giveMoney(Player player, double amount) {
        if (useVault && amount > 0) {
            vault.deposit(player, amount);
        }
    }
}
