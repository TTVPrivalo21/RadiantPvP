package dev.privalo.pvp.duel;

import dev.privalo.pvp.util.ItemCodec;
import dev.privalo.pvp.util.Locs;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.logging.Logger;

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

    private PlayerSnapshot(ConfigurationSection data, Logger logger) {
        location = Locs.parse(data.getString("location"));
        String items = data.getString("contents", "");
        contents = ItemCodec.decodeAll(items, ItemCodec.slots(items), logger);
        level = data.getInt("level");
        exp = (float) data.getDouble("exp");
        health = data.getDouble("health", 20);
        food = data.getInt("food", 20);
        saturation = (float) data.getDouble("saturation");
        gameMode = GameMode.valueOf(data.getString("gamemode", "SURVIVAL"));
        effects = new ArrayList<>();
        for (Object effect : data.getList("effects", List.of())) {
            if (effect instanceof PotionEffect potion) {
                effects.add(potion);
            }
        }
        fireTicks = data.getInt("fire");
        allowFlight = data.getBoolean("flight");
    }

    /** Reads a snapshot written by {@link #write}. */
    static PlayerSnapshot read(ConfigurationSection data, Logger logger) {
        if (!data.isString("contents")) {
            throw new IllegalArgumentException("falta 'contents'");
        }
        return new PlayerSnapshot(data, logger);
    }

    void write(ConfigurationSection data) {
        data.set("location", Locs.serialize(location));
        data.set("contents", ItemCodec.encodeAll(contents));
        data.set("level", level);
        data.set("exp", exp);
        data.set("health", health);
        data.set("food", food);
        data.set("saturation", saturation);
        data.set("gamemode", gameMode.name());
        data.set("effects", effects);
        data.set("fire", fireTicks);
        data.set("flight", allowFlight);
    }

    /** Position before the duel; null when its world is no longer loaded. */
    public Location location() {
        return location;
    }

    /** Puts the player back exactly as they were (inventory, stats, effects, position). */
    public void restore(Player player, boolean teleport) {
        // the cursor and the 2x2 grid are not part of the contents: closing would hand their items back
        player.setItemOnCursor(null);
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top.getType() == InventoryType.CRAFTING) {
            top.clear();
        }
        player.closeInventory();
        player.getInventory().setContents(Arrays.copyOf(contents, player.getInventory().getSize()));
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
        if (teleport && location != null) {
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
