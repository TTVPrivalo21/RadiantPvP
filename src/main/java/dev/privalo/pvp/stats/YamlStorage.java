package dev.privalo.pvp.stats;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** YAML fallback backend: data/stats.yml kept in memory and rewritten on every batch save. */
public final class YamlStorage implements StatsStorage {

    private final File file;
    private YamlConfiguration yaml = new YamlConfiguration();

    public YamlStorage(File file) {
        this.file = file;
    }

    @Override
    public void open() throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("No se pudo crear " + parent);
        }
        yaml = new YamlConfiguration();
        if (file.isFile()) {
            yaml.load(file);
        }
    }

    @Override
    public PlayerStats load(UUID uuid) {
        ConfigurationSection section = yaml.getConfigurationSection(uuid.toString());
        return section == null ? null : read(uuid, section);
    }

    @Override
    public PlayerStats findByName(String name) {
        for (String key : yaml.getKeys(false)) {
            ConfigurationSection section = yaml.getConfigurationSection(key);
            if (section != null && name.equalsIgnoreCase(section.getString("name"))) {
                try {
                    return read(UUID.fromString(key), section);
                } catch (IllegalArgumentException ex) {
                    return null;
                }
            }
        }
        return null;
    }

    @Override
    public void saveAll(Collection<PlayerStats> stats) throws IOException {
        if (stats.isEmpty()) {
            return;
        }
        for (PlayerStats s : stats) {
            String base = s.uuid() + ".";
            yaml.set(base + "name", s.name());
            yaml.set(base + "kills", s.kills());
            yaml.set(base + "deaths", s.deaths());
            yaml.set(base + "streak", s.streak());
            yaml.set(base + "best-streak", s.bestStreak());
            yaml.set(base + "duel-wins", s.duelWins());
            yaml.set(base + "duel-losses", s.duelLosses());
            yaml.set(base + "elo", s.elo());
            yaml.set(base + "points", s.points());
            yaml.set(base + "bounty", s.bounty());
            yaml.set(base + "hud", s.hud());
        }
        yaml.save(file);
    }

    @Override
    public List<PlayerStats> top(TopStat stat, int limit) {
        List<PlayerStats> all = new ArrayList<>();
        for (String key : yaml.getKeys(false)) {
            ConfigurationSection section = yaml.getConfigurationSection(key);
            if (section == null) {
                continue;
            }
            try {
                all.add(read(UUID.fromString(key), section));
            } catch (IllegalArgumentException ignored) {
                // a key that is not a UUID was added by hand: it is not a player entry
            }
        }
        all.sort(stat.comparator().reversed());
        return all.size() > limit ? new ArrayList<>(all.subList(0, limit)) : all;
    }

    @Override
    public void close() {
        yaml = new YamlConfiguration();
    }

    @Override
    public String name() {
        return "YAML";
    }

    private static PlayerStats read(UUID uuid, ConfigurationSection s) {
        return new PlayerStats(uuid, s.getString("name", "?"), s.getInt("kills"), s.getInt("deaths"), s.getInt("streak"),
                s.getInt("best-streak"), s.getInt("duel-wins"), s.getInt("duel-losses"), s.getInt("elo", 1000),
                s.getDouble("points"), s.getDouble("bounty"), s.getBoolean("hud", true));
    }
}
