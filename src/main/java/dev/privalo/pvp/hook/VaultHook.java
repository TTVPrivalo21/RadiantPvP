package dev.privalo.pvp.hook;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * Optional Vault economy accessed through reflection, so the plugin neither needs Vault
 * at compile time nor at runtime.
 */
public final class VaultHook {

    private Object economy;
    private Method deposit;
    private Method withdraw;
    private Method has;
    private Method format;

    /** Looks up Vault's Economy provider; returns true when one is registered. */
    public boolean setup(Logger logger) {
        economy = null;
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            return false;
        }
        try {
            Class<?> type = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> registration = Bukkit.getServicesManager().getRegistration(type);
            if (registration == null) {
                logger.info("Vault encontrado pero sin plugin de economía; se usarán puntos.");
                return false;
            }
            deposit = type.getMethod("depositPlayer", OfflinePlayer.class, double.class);
            withdraw = type.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
            has = type.getMethod("has", OfflinePlayer.class, double.class);
            format = type.getMethod("format", double.class);
            economy = registration.getProvider();
            logger.info("Economía de Vault enlazada: " + registration.getPlugin().getName() + ".");
            return true;
        } catch (ReflectiveOperationException | LinkageError ex) {
            logger.warning("No se pudo enlazar con Vault: " + ex.getMessage());
            economy = null;
            return false;
        }
    }

    public boolean available() {
        return economy != null;
    }

    public boolean has(OfflinePlayer player, double amount) {
        Object result = call(has, player, amount);
        return result instanceof Boolean b && b;
    }

    public boolean withdraw(OfflinePlayer player, double amount) {
        if (!has(player, amount)) {
            return false;
        }
        return success(call(withdraw, player, amount));
    }

    public boolean deposit(OfflinePlayer player, double amount) {
        return success(call(deposit, player, amount));
    }

    public String format(double amount) {
        Object result = call(format, amount);
        return result == null ? String.valueOf(amount) : String.valueOf(result);
    }

    private Object call(Method method, Object... args) {
        if (economy == null) {
            return null;
        }
        try {
            return method.invoke(economy, args);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    /** EconomyResponse#transactionSuccess() through reflection. */
    private static boolean success(Object response) {
        if (response == null) {
            return false;
        }
        try {
            Object ok = response.getClass().getMethod("transactionSuccess").invoke(response);
            return ok instanceof Boolean b && b;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }
}
