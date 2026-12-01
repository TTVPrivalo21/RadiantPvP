package dev.privalo.pvp.duel;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Everything a duel changes about a player, restored when it ends. */
public final class PlayerSnapshot {

    private final Location location;
    private final ItemStack[] contents;
    private final int level;
    private final float exp;
    private final double health;
    private final int food;
    private final float saturation;
    private final GameMode gameMode;
    private final List<PotionEffect> effects;
    private final int fireTicks;
    private final boolean allowFlight;

    public PlayerSnapshot(Player player) {
        location = player.getLocation().clone();
        ItemStack[] items = player.getInventory().getContents();
        contents = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            contents[i] = items[i] == null ? null : items[i].clone();
        }
        level = player.getLevel();
        exp = player.getExp();
        health = player.getHealth();
        food = player.getFoodLevel();
        saturation = player.getSaturation();
        gameMode = player.getGameMode();
        Collection<PotionEffect> active = player.getActivePotionEffects();
        effects = new ArrayList<>(active);
        fireTicks = player.getFireTicks();
        allowFlight = player.getAllowFlight();
    }

    public Location location() {
        return location;
    }

    /** Puts the player back exactly as they were (inventory, stats, effects, position). */
    public void restore(Player player, boolean teleport) {
        player.closeInventory();
        player.getInventory().setContents(contents);
        player.setLevel(level);
        player.setExp(exp);
        player.setGameMode(gameMode);
        AttributeInstance max = player.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = max == null ? 20 : max.getValue();
        player.setHealth(Math.max(0.5, Math.min(health, maxHealth)));
        player.setFoodLevel(food);
        player.setSaturation(saturation);
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
        player.addPotionEffects(effects);
        player.setFireTicks(fireTicks);
        player.setFallDistance(0f);
        player.setAllowFlight(allowFlight);
        if (teleport) {
            player.teleport(location);
        }
        player.updateInventory();
    }

    /** Clean state for the fight: full health and food, no effects, survival. */
    public static void prepare(Player player) {
        player.closeInventory();
        player.setGameMode(GameMode.SURVIVAL);
        AttributeInstance max = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(max == null ? 20 : max.getValue());
        player.setFoodLevel(20);
        player.setSaturation(20f);
        player.setFireTicks(0);
        player.setFallDistance(0f);
        player.setFlying(false);
        player.setAllowFlight(false);
        for (PotionEffect effect : player.getActivePotionEffects()) {
            player.removePotionEffect(effect.getType());
        }
    }
}
