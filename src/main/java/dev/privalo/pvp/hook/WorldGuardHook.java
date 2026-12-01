package dev.privalo.pvp.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Optional WorldGuard region lookup through reflection (no compile-time dependency):
 * WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery().getApplicableRegions(adapt(loc)).
 */
public final class WorldGuardHook {

    private Object query;
    private Method adapt;
    private Method applicable;
    private Method regionId;

    public boolean setup(Logger logger) {
        query = null;
        Plugin worldGuard = Bukkit.getPluginManager().getPlugin("WorldGuard");
        if (worldGuard == null || !worldGuard.isEnabled()) {
            return false;
        }
        try {
            ClassLoader loader = worldGuard.getClass().getClassLoader();
            Class<?> wgClass = Class.forName("com.sk89q.worldguard.WorldGuard", true, loader);
            Class<?> platformClass = Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform", true, loader);
            Class<?> containerClass = Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer", true, loader);
            Class<?> queryClass = Class.forName("com.sk89q.worldguard.protection.regions.RegionQuery", true, loader);
            Class<?> weLocation = Class.forName("com.sk89q.worldedit.util.Location", true, loader);
            Class<?> adapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter", true, loader);
            Class<?> regionClass = Class.forName("com.sk89q.worldguard.protection.regions.ProtectedRegion", true, loader);

            Object instance = wgClass.getMethod("getInstance").invoke(null);
            Object platform = wgClass.getMethod("getPlatform").invoke(instance);
            Object container = platformClass.getMethod("getRegionContainer").invoke(platform);
            query = containerClass.getMethod("createQuery").invoke(container);
            adapt = adapter.getMethod("adapt", Location.class);
            applicable = queryClass.getMethod("getApplicableRegions", weLocation);
            regionId = regionClass.getMethod("getId");
            logger.info("WorldGuard detectado: sus regiones pueden ser zonas seguras.");
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            logger.warning("No se pudo enlazar con WorldGuard (" + ex.getClass().getSimpleName() + "); solo se usan zonas por coordenadas.");
            query = null;
            return false;
        }
    }

    public boolean available() {
        return query != null;
    }

    /** True when the location is inside any region whose id is in {@code regions} (lower-case ids). */
    public boolean inAny(Location location, Set<String> regions) {
        if (query == null || regions.isEmpty()) {
            return false;
        }
        try {
            Object set = applicable.invoke(query, adapt.invoke(null, location));
            if (set instanceof Iterable<?> iterable) {
                for (Object region : iterable) {
                    Object id = regionId.invoke(region);
                    if (id != null && regions.contains(String.valueOf(id).toLowerCase(Locale.ROOT))) {
                        return true;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
        return false;
    }
}
