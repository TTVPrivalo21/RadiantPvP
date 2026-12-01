package dev.privalo.pvp.util;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Locale;

/** Native sounds, particles and potion effects parsed from config strings. */
public final class Fx {

    public static final Color RED = Color.fromRGB(0xEF, 0x44, 0x44);
    public static final Color RED_LIGHT = Color.fromRGB(0xFC, 0xA5, 0xA5);

    private Fx() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    /** "entity.player.levelup:1:1.2" → plays it for one player at their position. */
    public static void sound(Player player, String spec) {
        Sound parsed = Sound.parse(spec);
        if (parsed != null) {
            player.playSound(player.getLocation(), parsed.key(), parsed.volume(), parsed.pitch());
        }
    }

    /** Plays a sound in the world at a location (everyone nearby hears it). */
    public static void sound(Location location, String spec) {
        Sound parsed = Sound.parse(spec);
        if (parsed != null && location.getWorld() != null) {
            location.getWorld().playSound(location, parsed.key(), parsed.volume(), parsed.pitch());
        }
    }

    /** Parsed sound spec. */
    public record Sound(String key, float volume, float pitch) {

        public static Sound parse(String spec) {
            if (spec == null || spec.isBlank()) {
                return null;
            }
            String[] parts = spec.trim().split(":");
            int index = 0;
            String key = parts[index++].toLowerCase(Locale.ROOT);
            // allow "minecraft:entity.x:1:1"
            if (key.equals("minecraft") && parts.length > 1) {
                key = parts[index++].toLowerCase(Locale.ROOT);
            }
            float volume = 1f;
            float pitch = 1f;
            try {
                if (parts.length > index) {
                    volume = Float.parseFloat(parts[index++]);
                }
                if (parts.length > index) {
                    pitch = Float.parseFloat(parts[index]);
                }
            } catch (NumberFormatException ex) {
                return null;
            }
            return new Sound(key, volume, pitch);
        }
    }

    /** Particle by name (FLAME, soul_fire_flame...); only particles that need no extra data. */
    public static Particle particle(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        NamespacedKey key = NamespacedKey.fromString(name.trim().toLowerCase(Locale.ROOT));
        Particle particle = key == null ? null : Registry.PARTICLE_TYPE.get(key);
        if (particle == null || particle.getDataType() != Void.class) {
            return null;
        }
        return particle;
    }

    public static void burst(Location location, Particle particle, int count) {
        World world = location.getWorld();
        if (world != null && particle != null) {
            world.spawnParticle(particle, location, count, 0.4, 0.6, 0.4, 0.05);
        }
    }

    public static void dust(Location location, Color color, float size, int count, double spread) {
        World world = location.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.DUST, location, count, spread, spread, spread, 0, new Particle.DustOptions(color, size));
        }
    }

    /** Horizontal ring of red dust (KOTH borders, safezone bounces). */
    public static void ring(Location center, double radius, int points) {
        World world = center.getWorld();
        if (world == null) {
            return;
        }
        Particle.DustOptions dust = new Particle.DustOptions(RED, 1.4f);
        for (int i = 0; i < points; i++) {
            double angle = 2 * Math.PI * i / points;
            Location point = center.clone().add(Math.cos(angle) * radius, 0.2, Math.sin(angle) * radius);
            world.spawnParticle(Particle.DUST, point, 1, 0, 0, 0, 0, dust);
        }
    }

    /** Vertical beam of red dust (supply drop markers). */
    public static void beam(Location base, int height) {
        World world = base.getWorld();
        if (world == null) {
            return;
        }
        Particle.DustOptions dust = new Particle.DustOptions(RED, 2.0f);
        for (int y = 0; y < height; y += 2) {
            world.spawnParticle(Particle.DUST, base.clone().add(0.5, y, 0.5), 2, 0.1, 0.5, 0.1, 0, dust);
        }
    }

    /** "speed:1:8" → Speed I for 8 seconds; null when malformed or unknown. */
    public static PotionEffect effect(String spec) {
        if (spec == null || spec.isBlank()) {
            return null;
        }
        String[] parts = spec.trim().split(":");
        NamespacedKey key = NamespacedKey.fromString(parts[0].trim().toLowerCase(Locale.ROOT));
        PotionEffectType type = key == null ? null : Registry.EFFECT.get(key);
        if (type == null) {
            return null;
        }
        try {
            int level = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 1;
            int seconds = parts.length > 2 ? Integer.parseInt(parts[2].trim()) : 10;
            return new PotionEffect(type, Math.max(1, seconds) * 20, Math.max(0, level - 1), false, true, true);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
