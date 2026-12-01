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
        try (InputStream in = plugin.getResource(name)) {
            if (in != null) {
                loaded.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudieron leer los valores por defecto de " + name + ": " + ex.getMessage());
        }
        config = loaded;
    }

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
