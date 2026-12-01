package dev.privalo.pvp.util;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** A YAML file in the data folder, created from the jar copy and backed by the jar copy as defaults. */
public final class ConfigFile {

    private final JavaPlugin plugin;
    private final String name;
    private final File file;
    private YamlConfiguration config = new YamlConfiguration();

    public ConfigFile(JavaPlugin plugin, String name) {
        this.plugin = plugin;
        this.name = name;
        this.file = new File(plugin.getDataFolder(), name);
    }

    public void load() {
        if (!file.isFile()) {
            plugin.saveResource(name, false);
        }
        YamlConfiguration loaded = new YamlConfiguration();
        try {
            loaded.load(file);
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().severe(name + " no es un YAML válido (" + ex.getMessage() + "); se usan los valores por defecto.");
            loaded = new YamlConfiguration();
        }
        YamlConfiguration defaults = null;
        try (InputStream in = plugin.getResource(name)) {
            if (in != null) {
                defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
                loaded.setDefaults(defaults);
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudieron leer los valores por defecto de " + name + ": " + ex.getMessage());
        }
        config = loaded;
        if (defaults != null) {
            addMissingKeys(defaults);
        }
    }

    /**
     * After an update the file on disk lacks the new keys, and Bukkit returns empty sections for them;
     * so missing keys are copied from the jar copy (existing values and comments are kept).
     */
    private void addMissingKeys(YamlConfiguration defaults) {
        int missing = 0;
        for (String key : defaults.getKeys(true)) {
            if (defaults.isConfigurationSection(key) || config.isSet(key) || userContent(key)) {
                continue;
            }
            config.set(key, defaults.get(key));
            missing++;
        }
        if (missing == 0) {
            return;
        }
        save();
        plugin.getLogger().info(name + ": " + missing + " clave(s) nueva(s) añadida(s) desde la versión actual.");
    }

    /** Content the user manages (kits, tiers, arenas, hills, zones): an entry they deleted must not come back. */
    private boolean userContent(String key) {
        for (String prefix : USER_CONTENT) {
            // get(path, null) ignores the jar defaults: only the user's own section counts
            if (key.startsWith(prefix) && config.get(prefix.substring(0, prefix.length() - 1), null)
                    instanceof org.bukkit.configuration.ConfigurationSection) {
                return true;
            }
        }
        return false;
    }

    private static final String[] USER_CONTENT = {"kits.", "tiers.", "arenas.", "koth.hills.", "safezones.zones."};

    public YamlConfiguration get() {
        return config;
    }

    /** Writes the file (comments are kept by Paper's YAML implementation). */
    public void save() {
        try {
            config.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo guardar " + name + ": " + ex.getMessage());
        }
    }
}
