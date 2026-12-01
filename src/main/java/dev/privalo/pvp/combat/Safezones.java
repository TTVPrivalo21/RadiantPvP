package dev.privalo.pvp.combat;

import dev.privalo.pvp.RadiantPvP;
import dev.privalo.pvp.hook.WorldGuardHook;
import dev.privalo.pvp.util.Locs;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Safe zones from combat.yml (coordinates) plus optional WorldGuard regions. */
public final class Safezones {

    /** Axis-aligned box in one world (inclusive block bounds). */
    public record Zone(String name, String world, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {

        public boolean contains(Location location) {
            if (location.getWorld() == null || !location.getWorld().getName().equals(world)) {
                return false;
            }
            double x = location.getX();
            double y = location.getY();
            double z = location.getZ();
            return x >= minX && x < maxX + 1 && y >= minY && y < maxY + 1 && z >= minZ && z < maxZ + 1;
        }

        public Location center(Location reference) {
            return new Location(reference.getWorld(), (minX + maxX + 1) / 2.0, reference.getY(), (minZ + maxZ + 1) / 2.0);
        }
    }

    private final RadiantPvP plugin;
    private final WorldGuardHook worldGuard = new WorldGuardHook();
    private final Map<String, Zone> zones = new LinkedHashMap<>();
    private final Set<String> regions = new HashSet<>();
    private final Map<UUID, Location[]> selections = new HashMap<>();
    private boolean enabled;

    public Safezones(RadiantPvP plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        YamlConfiguration config = plugin.combatConfig();
        enabled = config.getBoolean("safezones.enabled", true);
        zones.clear();
        ConfigurationSection section = config.getConfigurationSection("safezones.zones");
        if (section != null) {
            for (String name : section.getKeys(false)) {
                ConfigurationSection zone = section.getConfigurationSection(name);
                if (zone == null) {
                    continue;
                }
                double[] a = Locs.parseVector(zone.getString("min"));
                double[] b = Locs.parseVector(zone.getString("max"));
                String world = zone.getString("world");
                if (a == null || b == null || world == null) {
                    plugin.getLogger().warning("combat.yml: zona segura '" + name + "' mal definida (world, min \"x,y,z\", max \"x,y,z\").");
                    continue;
                }
                zones.put(name.toLowerCase(Locale.ROOT), new Zone(name, world, Math.min(a[0], b[0]), Math.min(a[1], b[1]),
                        Math.min(a[2], b[2]), Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])));
            }
        }
        regions.clear();
        for (String region : config.getStringList("safezones.worldguard-regions")) {
            regions.add(region.toLowerCase(Locale.ROOT));
        }
        if (!regions.isEmpty()) {
            worldGuard.setup(plugin.getLogger());
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean worldGuardLinked() {
        return worldGuard.available();
    }

    /** The coordinate zone containing the location, or null. */
    public Zone zoneAt(Location location) {
        for (Zone zone : zones.values()) {
            if (zone.contains(location)) {
                return zone;
            }
        }
        return null;
    }

    public boolean isSafe(Location location) {
        if (!enabled || location == null || location.getWorld() == null) {
            return false;
        }
        return zoneAt(location) != null || worldGuard.inAny(location, regions);
    }

    public List<String> names() {
        List<String> names = new ArrayList<>();
        for (Zone zone : zones.values()) {
            names.add(zone.name());
        }
        return names;
    }

    public void select(Player player, int index) {
        Location[] selection = selections.computeIfAbsent(player.getUniqueId(), k -> new Location[2]);
        selection[index] = player.getLocation().toBlockLocation();
    }

    /** Creates a zone from the player's pos1/pos2 and writes it to combat.yml; false without a valid selection. */
    public boolean create(Player player, String name) {
        Location[] selection = selections.get(player.getUniqueId());
        if (selection == null || selection[0] == null || selection[1] == null
                || !selection[0].getWorld().equals(selection[1].getWorld())) {
            return false;
        }
        YamlConfiguration config = plugin.combatConfig();
        String path = "safezones.zones." + name;
        config.set(path + ".world", selection[0].getWorld().getName());
        config.set(path + ".min", selection[0].getBlockX() + "," + selection[0].getBlockY() + "," + selection[0].getBlockZ());
        config.set(path + ".max", selection[1].getBlockX() + "," + selection[1].getBlockY() + "," + selection[1].getBlockZ());
        plugin.saveCombatConfig();
        selections.remove(player.getUniqueId());
        reload();
        return true;
    }

    public boolean delete(String name) {
        Zone zone = zones.get(name.toLowerCase(Locale.ROOT));
        if (zone == null) {
            return false;
        }
        plugin.combatConfig().set("safezones.zones." + zone.name(), null);
        plugin.saveCombatConfig();
        reload();
        return true;
    }

    /** Safe spot on the surface at the centre of a coordinate zone, or null (unknown zone / world not loaded). */
    public Location teleportTarget(String name) {
        Zone zone = zones.get(name.toLowerCase(Locale.ROOT));
        org.bukkit.World world = zone == null ? null : org.bukkit.Bukkit.getWorld(zone.world());
        if (world == null) {
            return null;
        }
        int x = (int) Math.floor((zone.minX() + zone.maxX() + 1) / 2.0);
        int z = (int) Math.floor((zone.minZ() + zone.maxZ() + 1) / 2.0);
        return world.getHighestBlockAt(x, z).getLocation().add(0.5, 1, 0.5);
    }

    public void forget(UUID player) {
        selections.remove(player);
    }
}
