package dev.privalo.pvp.duel;

import dev.privalo.pvp.RadiantPvP;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * Copy on disk of what each duelist had before the duel (data/duels/&lt;uuid&gt;.yml). It is written before the kit is
 * given and deleted once the player got everything back and was saved, so a crash or a disconnection while dead
 * never costs anyone their inventory.
 */
final class DuelRecovery {

    private final RadiantPvP plugin;
    private final Path folder;

    DuelRecovery(RadiantPvP plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "data/duels").toPath();
    }

    private Path file(UUID uuid) {
        return folder.resolve(uuid + ".yml");
    }

    boolean exists(UUID uuid) {
        return Files.isRegularFile(file(uuid));
    }

    /** False when the copy could not be written (the duel must not start then). */
    boolean save(UUID uuid, PlayerSnapshot snapshot) {
        YamlConfiguration yaml = new YamlConfiguration();
        snapshot.write(yaml);
        Path target = file(uuid);
        Path temp = folder.resolve(uuid + ".tmp");
        try {
            Files.createDirectories(folder);
            Files.writeString(temp, yaml.saveToString(), StandardCharsets.UTF_8);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException ex) {
            plugin.getLogger().severe("No se pudo guardar data/duels/" + uuid + ".yml: " + ex.getMessage());
            return false;
        }
    }

    /** Null when there is no copy or it cannot be read (the file is set aside for the admin). */
    PlayerSnapshot load(UUID uuid) {
        if (!exists(uuid)) {
            return null;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(Files.readString(file(uuid), StandardCharsets.UTF_8));
            return PlayerSnapshot.read(yaml, plugin.getLogger());
        } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
            plugin.getLogger().severe("No se pudo leer data/duels/" + uuid + ".yml (se guarda como .damaged): " + ex.getMessage());
            try {
                // out of the way, so the next duel does not overwrite it
                Files.move(file(uuid), folder.resolve(uuid + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException move) {
                plugin.getLogger().severe("No se pudo apartar data/duels/" + uuid + ".yml: " + move.getMessage());
            }
            return null;
        }
    }

    void delete(UUID uuid) {
        try {
            Files.deleteIfExists(file(uuid));
        } catch (IOException ex) {
            plugin.getLogger().severe("No se pudo borrar data/duels/" + uuid + ".yml: " + ex.getMessage());
        }
    }
}
