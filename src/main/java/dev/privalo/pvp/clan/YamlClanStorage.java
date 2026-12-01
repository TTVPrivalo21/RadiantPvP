package dev.privalo.pvp.clan;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** YAML fallback: data/clans.yml kept in memory and rewritten after each change. */
public final class YamlClanStorage implements ClanStorage {

    private final File file;
    private YamlConfiguration yaml = new YamlConfiguration();

    public YamlClanStorage(File file) {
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
    public List<Clan.Snapshot> loadAll() {
        List<Clan.Snapshot> list = new ArrayList<>();
        for (String key : yaml.getKeys(false)) {
            ConfigurationSection s = yaml.getConfigurationSection(key);
            if (s == null) {
                continue;
            }
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            List<Clan.MemberSnapshot> members = new ArrayList<>();
            ConfigurationSection ms = s.getConfigurationSection("members");
            if (ms != null) {
                for (String raw : ms.getKeys(false)) {
                    try {
                        members.add(new Clan.MemberSnapshot(UUID.fromString(raw), ms.getString(raw + ".name", "?"),
                                ClanRole.parse(ms.getString(raw + ".role")), ms.getInt(raw + ".elo", 1000), ms.getLong(raw + ".joined")));
                    } catch (IllegalArgumentException ignored) {
                        // a member key that is not a UUID was added by hand: skip it
                    }
                }
            }
            list.add(new Clan.Snapshot(id, s.getString("name", "?"), s.getString("tag", "?"), s.getLong("created"),
                    s.getBoolean("friendly-fire"), s.getInt("kills"), s.getInt("deaths"), s.getInt("duel-wins"), members));
        }
        return list;
    }

    @Override
    public void save(List<Clan.Snapshot> clans) throws IOException {
        if (clans.isEmpty()) {
            return;
        }
        for (Clan.Snapshot clan : clans) {
            String base = clan.id().toString();
            yaml.set(base, null);
            yaml.set(base + ".name", clan.name());
            yaml.set(base + ".tag", clan.tag());
            yaml.set(base + ".created", clan.created());
            yaml.set(base + ".friendly-fire", clan.friendlyFire());
            yaml.set(base + ".kills", clan.kills());
            yaml.set(base + ".deaths", clan.deaths());
            yaml.set(base + ".duel-wins", clan.duelWins());
            for (Clan.MemberSnapshot m : clan.members()) {
                String path = base + ".members." + m.uuid();
                yaml.set(path + ".name", m.name());
                yaml.set(path + ".role", m.role().name());
                yaml.set(path + ".elo", m.elo());
                yaml.set(path + ".joined", m.joined());
            }
        }
        yaml.save(file);
    }

    @Override
    public void delete(UUID clanId) throws IOException {
        yaml.set(clanId.toString(), null);
        yaml.save(file);
    }

    @Override
    public String name() {
        return "YAML";
    }
}
