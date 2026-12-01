import dev.privalo.pvp.util.Durations;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Offline validation of RadiantPvP's shipped YAML (no server needed):
 * syntax, required keys, durations, enums, materials, kits, loot, tiers, sounds, effects,
 * MiniMessage parsing and that every message key used in the code exists in config.yml.
 *
 * Usage: java ValidateYaml <resources-dir> <comma-separated-literals-from-code>
 */
public final class ValidateYaml {

    private static final List<String> errors = new ArrayList<>();
    private static final List<String> warnings = new ArrayList<>();
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Set<String> CODE_ONLY_LITERALS = Set.of("best-streak", "duel-wins", "duel-losses", "friendly-fire", "war-kills", "war-points", "slots-level", "chest-level");

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        String[] literals = args.length > 1 && !args[1].isBlank() ? args[1].split(",") : new String[0];

        YamlConfiguration config = load(dir, "config.yml");
        YamlConfiguration combat = load(dir, "combat.yml");
        YamlConfiguration streaks = load(dir, "streaks.yml");
        YamlConfiguration duels = load(dir, "duels.yml");
        YamlConfiguration events = load(dir, "events.yml");
        YamlConfiguration clans = load(dir, "clans.yml");
        YamlConfiguration plugin = load(dir, "plugin.yml");
        if (!errors.isEmpty()) {
            finish();
            return;
        }

        // plugin.yml
        require(plugin, "plugin.yml", "name", "version", "main", "api-version");
        for (String command : List.of("pvp", "duel", "bounty", "clan", "clanchat")) {
            if (!plugin.isConfigurationSection("commands." + command)) {
                errors.add("plugin.yml: falta el comando '" + command + "'");
            }
        }

        // config.yml
        oneOf(config, "config.yml", "storage.type", "sqlite", "yaml");
        oneOf(config, "config.yml", "currency", "auto", "vault", "points");
        oneOf(config, "config.yml", "update-checker.source", "github", "spigot");
        duration(config, "config.yml", "storage.save-interval", "hud.display-time", "hud.combo-timeout");
        if (!config.getString("update-checker.github-repo", "").matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) {
            errors.add("config.yml: update-checker.github-repo debe ser usuario/repositorio");
        }
        if (!config.isInt("update-checker.spigot-resource-id")) {
            errors.add("config.yml: update-checker.spigot-resource-id debe ser un número entero");
        }
        if (!config.getString("update-checker.spigot-author-url", "").matches("https://www\\.spigotmc\\.org/resources/authors/[^/]*\\.\\d+/?")) {
            errors.add("config.yml: update-checker.spigot-author-url no tiene el formato .../authors/nombre.ID/");
        }
        ConfigurationSection messages = config.getConfigurationSection("messages");
        if (messages == null) {
            errors.add("config.yml: falta la sección messages");
        } else {
            for (String key : messages.getKeys(false)) {
                miniMessage("config.yml messages." + key, messages.getString(key));
            }
        }
        miniMessage("config.yml hud.hit", config.getString("hud.hit"));

        // combat.yml
        duration(combat, "combat.yml", "duration", "logout.npc.lifetime");
        oneOf(combat, "combat.yml", "logout.punishment", "KILL", "NPC", "NONE");
        entity(combat.getString("logout.npc.entity"));
        miniMessage("combat.yml display.actionbar-text", combat.getString("display.actionbar-text"));
        miniMessage("combat.yml display.bossbar-text", combat.getString("display.bossbar-text"));
        miniMessage("combat.yml logout.npc.name", combat.getString("logout.npc.name"));
        sound("combat.yml display.tag-sound", combat.getString("display.tag-sound"));
        sound("combat.yml display.untag-sound", combat.getString("display.untag-sound"));
        if (combat.getStringList("blocked-commands").isEmpty()) {
            warnings.add("combat.yml: blocked-commands está vacío");
        }
        ConfigurationSection zones = combat.getConfigurationSection("safezones.zones");
        if (zones != null) {
            for (String name : zones.getKeys(false)) {
                if (!vector(zones.getString(name + ".min")) || !vector(zones.getString(name + ".max")) || zones.getString(name + ".world") == null) {
                    errors.add("combat.yml: zona segura '" + name + "' necesita world, min \"x,y,z\" y max \"x,y,z\"");
                }
            }
        }

        // streaks.yml
        duration(streaks, "streaks.yml", "anti-farm.same-victim-cooldown");
        ConfigurationSection tiers = streaks.getConfigurationSection("tiers");
        if (tiers == null || tiers.getKeys(false).isEmpty()) {
            errors.add("streaks.yml: no hay tiers");
        } else {
            for (String key : tiers.getKeys(false)) {
                String where = "streaks.yml tiers." + key;
                try {
                    if (Integer.parseInt(key) <= 0) {
                        errors.add(where + ": la clave debe ser un número > 0");
                    }
                } catch (NumberFormatException ex) {
                    errors.add(where + ": la clave debe ser un número de kills");
                }
                ConfigurationSection tier = tiers.getConfigurationSection(key);
                if (tier == null) {
                    errors.add(where + ": debe ser una sección");
                    continue;
                }
                miniMessage(where + ".broadcast", tier.getString("broadcast"));
                miniMessage(where + ".title", tier.getString("title"));
                sound(where + ".sound", tier.getString("sound"));
                String particle = tier.getString("particle");
                if (particle != null && !particle.matches("[A-Za-z_]+")) {
                    errors.add(where + ".particle: nombre inválido '" + particle + "'");
                }
                for (String effect : tier.getStringList("rewards.effects")) {
                    if (!effect.matches("[a-z_]+:\\d+:\\d+")) {
                        errors.add(where + ".rewards.effects: '" + effect + "' debe ser efecto:nivel:segundos");
                    }
                }
            }
        }

        // duels.yml
        duration(duels, "duels.yml", "request-timeout", "max-duration", "end-delay");
        ConfigurationSection kits = duels.getConfigurationSection("kits");
        Set<String> kitNames = new HashSet<>();
        kitNames.add("inventory");
        if (kits != null) {
            for (String kit : kits.getKeys(false)) {
                kitNames.add(kit.toLowerCase(Locale.ROOT));
                ConfigurationSection armor = kits.getConfigurationSection(kit + ".armor");
                if (armor != null) {
                    for (String piece : armor.getKeys(false)) {
                        if (!Set.of("helmet", "chestplate", "leggings", "boots", "offhand").contains(piece)) {
                            errors.add("duels.yml kits." + kit + ".armor: pieza desconocida '" + piece + "'");
                        }
                        ConfigurationSection section = armor.getConfigurationSection(piece);
                        item("duels.yml kits." + kit + ".armor." + piece, section == null ? null : section.getValues(false));
                    }
                }
                for (Map<?, ?> map : kits.getMapList(kit + ".items")) {
                    item("duels.yml kits." + kit + ".items", map);
                    Object slot = map.get("slot");
                    if (slot != null && (!(slot instanceof Integer i) || i < 0 || i > 35)) {
                        errors.add("duels.yml kits." + kit + ".items: slot " + slot + " fuera de 0-35");
                    }
                }
            }
        }
        if (!kitNames.contains(duels.getString("default-kit", "inventory").toLowerCase(Locale.ROOT))) {
            errors.add("duels.yml: default-kit '" + duels.getString("default-kit") + "' no existe");
        }
        ConfigurationSection arenas = duels.getConfigurationSection("arenas");
        if (arenas != null) {
            for (String arena : arenas.getKeys(false)) {
                for (String spawn : arenas.getStringList(arena + ".spawns")) {
                    if (spawn.split(",").length < 4) {
                        errors.add("duels.yml arenas." + arena + ": punto '" + spawn + "' debe ser mundo,x,y,z[,yaw,pitch]");
                    }
                }
            }
        }

        // events.yml
        duration(events, "events.yml", "koth.every", "koth.capture-time", "koth.max-duration", "supply-drop.every",
                "supply-drop.fall-delay", "supply-drop.unlock-time", "supply-drop.despawn-after");
        oneOf(events, "events.yml", "koth.bossbar-scope", "all", "world");
        oneOf(events, "events.yml", "supply-drop.bossbar-scope", "all", "world");
        for (String path : List.of("koth.bossbar-text", "koth.status-idle", "koth.status-capturing", "koth.status-contested",
                "supply-drop.bossbar-incoming", "supply-drop.bossbar-landed", "supply-drop.status-locked",
                "supply-drop.status-unlocking", "supply-drop.status-open")) {
            miniMessage("events.yml " + path, events.getString(path));
        }
        ConfigurationSection hills = events.getConfigurationSection("koth.hills");
        if (hills != null) {
            for (String hill : hills.getKeys(false)) {
                String center = hills.getString(hill + ".center", "");
                if (center.split(",").length < 4) {
                    errors.add("events.yml koth.hills." + hill + ": center debe ser mundo,x,y,z");
                }
                String capture = hills.getString(hill + ".capture-time");
                if (capture != null && !Durations.valid(capture)) {
                    errors.add("events.yml koth.hills." + hill + ".capture-time: duración inválida");
                }
            }
        }
        for (String location : events.getStringList("supply-drop.locations")) {
            if (location.split(",").length < 4) {
                errors.add("events.yml supply-drop.locations: '" + location + "' debe ser mundo,x,y,z");
            }
        }
        List<Map<?, ?>> loot = events.getMapList("supply-drop.loot");
        if (loot.isEmpty()) {
            errors.add("events.yml: supply-drop.loot está vacío");
        }
        for (Map<?, ?> map : loot) {
            item("events.yml supply-drop.loot", map);
            Object chance = map.get("chance");
            if (chance != null) {
                double value = Double.parseDouble(String.valueOf(chance));
                if (value < 0 || value > 1) {
                    errors.add("events.yml supply-drop.loot: chance " + value + " fuera de 0-1");
                }
            }
        }

        // clans.yml
        validateClans(clans);

        // literals used in the code: message keys must exist
        Set<String> knownKeys = new HashSet<>();
        for (YamlConfiguration yaml : List.of(config, combat, streaks, duels, events, clans)) {
            for (String path : yaml.getKeys(true)) {
                knownKeys.add(path.substring(path.lastIndexOf('.') + 1));
            }
        }
        int checked = 0;
        for (String literal : literals) {
            String key = literal.trim();
            if (key.isEmpty() || CODE_ONLY_LITERALS.contains(key)) {
                continue;
            }
            checked++;
            if (messages != null && messages.contains(key)) {
                continue;
            }
            if (!knownKeys.contains(key)) {
                errors.add("código: la clave '" + key + "' no existe en messages de config.yml ni en ningún .yml");
            }
        }
        System.out.println("Literales del código comprobados: " + checked);
        finish();
    }

    private static final List<String> GUI_TITLES = List.of("main", "main-no-clan", "members", "member", "invites", "top",
            "confirm", "chest", "flags", "relations", "picker", "requests", "upgrades", "pvp-admin", "admin-hills",
            "admin-safezones", "admin-arenas", "admin-clans", "admin-clan");
    private static final List<String> GUI_ITEMS = List.of("summary", "members", "flags", "relations", "chest", "home",
            "upgrades", "requests", "top", "invites", "create", "join-info", "leave", "disband", "back", "close", "previous",
            "next", "member", "promote", "demote", "kick", "make-leader", "invite", "no-invites", "top-entry", "top-sort",
            "top-empty", "confirm", "cancel", "flag-on", "flag-off", "ally", "enemy", "ally-request", "declare",
            "relations-empty", "picker-entry", "request", "no-requests", "bank", "bank-amount", "upgrade-slots",
            "upgrade-chest", "upgrade-level", "upgrade-maxed", "admin-status", "admin-koth-start", "admin-koth-stop",
            "admin-hills", "admin-drop-start", "admin-drop-here", "admin-drop-stop", "admin-safezones", "admin-arenas",
            "admin-clans", "admin-reload", "admin-hill", "admin-safezone", "admin-arena", "admin-empty", "admin-clan-entry",
            "admin-member", "admin-chest", "admin-bank");
    private static final List<String> FLAGS = List.of("friendly-fire", "ally-fire", "open-join", "member-join-quit-alerts",
            "officers-only-chest", "members-clan-home");
    private static final Set<String> ROLES = Set.of("LEADER", "OFFICER", "MEMBER");

    /** 1.2.0 sections: flags, relations, war, home, bank and upgrades. */
    private static void validateClanFeatures(YamlConfiguration clans, String file) {
        for (String flag : FLAGS) {
            String base = "flags." + flag;
            if (!clans.isConfigurationSection(base)) {
                errors.add(file + ": falta " + base);
                continue;
            }
            if (!clans.isBoolean(base + ".default")) {
                errors.add(file + ": " + base + ".default debe ser true/false");
            }
            if (!ROLES.contains(clans.getString(base + ".min-role", ""))) {
                errors.add(file + ": " + base + ".min-role debe ser LEADER, OFFICER o MEMBER");
            }
            for (String key : List.of("material", "material-off")) {
                if (Material.matchMaterial(clans.getString(base + "." + key, "")) == null) {
                    errors.add(file + ": " + base + "." + key + " no es un material válido");
                }
            }
            if (clans.getString(base + ".name") == null) {
                errors.add(file + ": falta " + base + ".name");
            }
        }
        for (String path : List.of("relations.min-role", "home.set-role", "bank.withdraw-role", "upgrades.min-role")) {
            if (!ROLES.contains(clans.getString(path, ""))) {
                errors.add(file + ": " + path + " debe ser LEADER, OFFICER o MEMBER");
            }
        }
        duration(clans, file, "relations.request-expire", "home.warmup");
        if (clans.getInt("relations.max-allies", -1) < 0) {
            errors.add(file + ": relations.max-allies debe ser >= 0");
        }
        for (String path : List.of("war.clan-points-per-kill", "war.player-points-per-kill")) {
            if (!clans.isInt(path) && !clans.isDouble(path)) {
                errors.add(file + ": " + path + " debe ser un número");
            }
        }
        if (clans.getDoubleList("bank.quick-amounts").isEmpty()) {
            errors.add(file + ": bank.quick-amounts está vacío");
        }
        for (String upgrade : List.of("slots", "chest", "level")) {
            List<Double> costs = clans.getDoubleList("upgrades." + upgrade + ".costs");
            if (costs.isEmpty()) {
                errors.add(file + ": upgrades." + upgrade + ".costs está vacío");
            }
            for (double cost : costs) {
                if (cost < 0) {
                    errors.add(file + ": upgrades." + upgrade + ".costs tiene un coste negativo");
                }
            }
        }
        int baseRows = clans.getInt("upgrades.chest.base-rows", -1);
        if (baseRows < 1 || baseRows > 6) {
            errors.add(file + ": upgrades.chest.base-rows debe estar entre 1 y 6");
        }
        if (clans.getInt("upgrades.slots.per-level", 0) < 1) {
            errors.add(file + ": upgrades.slots.per-level debe ser >= 1");
        }
    }

    private static void validateClans(YamlConfiguration clans) {
        String file = "clans.yml";
        int max = clans.getInt("max-members", -1);
        if (max < 2 || max > 28) {
            errors.add(file + ": max-members debe estar entre 2 y 28 (cabe en una página de GUI)");
        }
        for (String part : List.of("name", "tag")) {
            int min = clans.getInt(part + ".min-length", -1);
            int maxLength = clans.getInt(part + ".max-length", -1);
            if (min < 1 || maxLength < min) {
                errors.add(file + ": " + part + ".min-length/max-length inválidos");
            }
        }
        try {
            java.util.regex.Pattern.compile(clans.getString("allowed-pattern", ""));
        } catch (java.util.regex.PatternSyntaxException ex) {
            errors.add(file + ": allowed-pattern no es una expresión regular válida");
        }
        duration(clans, file, "invite-cooldown", "invite-expire");
        validateClanFeatures(clans, file);
        if (!clans.isBoolean("friendly-fire-default")) {
            errors.add(file + ": friendly-fire-default debe ser true/false");
        }
        miniMessage(file + " chat-format", clans.getString("chat-format"));
        for (String role : List.of("LEADER", "OFFICER", "MEMBER")) {
            if (clans.getString("roles." + role) == null) {
                errors.add(file + ": falta roles." + role);
            }
        }
        ConfigurationSection messages = clans.getConfigurationSection("messages");
        if (messages == null) {
            errors.add(file + ": falta la sección messages");
        } else {
            for (String key : messages.getKeys(false)) {
                if (key.equals("true") || key.equals("false")) {
                    errors.add(file + ": la clave '" + key + "' es yes/no/on/off sin comillas (YAML la convierte en booleano)");
                }
                miniMessage(file + " messages." + key, messages.getString(key));
            }
        }
        Material filler = Material.matchMaterial(clans.getString("gui.filler", ""));
        if (filler == null) {
            errors.add(file + ": gui.filler no es un material válido");
        }
        for (String title : GUI_TITLES) {
            String text = clans.getString("gui.titles." + title);
            if (text == null) {
                errors.add(file + ": falta gui.titles." + title);
            } else {
                miniMessage(file + " gui.titles." + title, text);
            }
        }
        for (String key : GUI_ITEMS) {
            ConfigurationSection item = clans.getConfigurationSection("gui.items." + key);
            if (item == null) {
                errors.add(file + ": falta el botón gui.items." + key);
                continue;
            }
            if (Material.matchMaterial(item.getString("material", "")) == null) {
                errors.add(file + ": gui.items." + key + ".material inválido '" + item.getString("material") + "'");
            }
            miniMessage(file + " gui.items." + key + ".name", item.getString("name"));
            for (String line : item.getStringList("lore")) {
                miniMessage(file + " gui.items." + key + ".lore", line);
            }
        }
    }

    private static YamlConfiguration load(File dir, String name) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(new File(dir, name));
        } catch (Exception ex) {
            errors.add(name + ": YAML inválido: " + ex.getMessage());
        }
        return yaml;
    }

    private static void require(YamlConfiguration yaml, String file, String... paths) {
        for (String path : paths) {
            if (!yaml.contains(path)) {
                errors.add(file + ": falta '" + path + "'");
            }
        }
    }

    private static void oneOf(YamlConfiguration yaml, String file, String path, String... allowed) {
        String value = yaml.getString(path);
        if (value == null) {
            errors.add(file + ": falta '" + path + "'");
            return;
        }
        for (String option : allowed) {
            if (option.equalsIgnoreCase(value)) {
                return;
            }
        }
        errors.add(file + ": " + path + " = '" + value + "' (válidos: " + String.join(", ", allowed) + ")");
    }

    private static void duration(YamlConfiguration yaml, String file, String... paths) {
        for (String path : paths) {
            String value = yaml.getString(path);
            if (value == null) {
                errors.add(file + ": falta la duración '" + path + "'");
            } else if (!Durations.valid(value)) {
                errors.add(file + ": " + path + " = '" + value + "' no es una duración (15s, 2m, 1h30m)");
            }
        }
    }

    private static void miniMessage(String where, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        try {
            String probe = text.replaceAll("%[a-z_]+%", "x");
            MM.deserialize(probe);
            int open = probe.length() - probe.replace("<", "").length();
            int close = probe.length() - probe.replace(">", "").length();
            if (open != close) {
                errors.add(where + ": '<' y '>' desequilibrados");
            }
        } catch (RuntimeException ex) {
            errors.add(where + ": MiniMessage inválido: " + ex.getMessage());
        }
    }

    private static void sound(String where, String spec) {
        if (spec == null || spec.isEmpty()) {
            return;
        }
        if (!spec.matches("(minecraft:)?[a-z0-9_.]+(:\\d+(\\.\\d+)?){0,2}")) {
            errors.add(where + ": sonido '" + spec + "' debe ser clave.del.sonido:volumen:tono");
        }
    }

    private static void entity(String name) {
        if (name == null) {
            errors.add("combat.yml: falta logout.npc.entity");
            return;
        }
        if (!name.matches("[A-Z_]+")) {
            errors.add("combat.yml: logout.npc.entity '" + name + "' debe ser un EntityType en mayúsculas");
        }
    }

    private static boolean vector(String text) {
        return text != null && text.matches("\\s*-?\\d+(\\.\\d+)?\\s*,\\s*-?\\d+(\\.\\d+)?\\s*,\\s*-?\\d+(\\.\\d+)?\\s*");
    }

    private static void item(String where, Map<?, ?> map) {
        if (map == null) {
            errors.add(where + ": ítem vacío");
            return;
        }
        Object material = map.get("material");
        if (material == null || Material.matchMaterial(String.valueOf(material)) == null) {
            errors.add(where + ": material inválido '" + material + "'");
        }
        Object amount = map.get("amount");
        if (amount != null && !String.valueOf(amount).matches("\\d+(-\\d+)?")) {
            errors.add(where + ": amount '" + amount + "' debe ser N o MIN-MAX");
        }
        Object enchants = map.get("enchants");
        if (enchants instanceof ConfigurationSection section) {
            enchants = section.getValues(false);
        }
        if (enchants != null) {
            if (!(enchants instanceof Map<?, ?> enchantMap)) {
                errors.add(where + ": enchants debe ser {encantamiento: nivel}");
            } else {
                for (Map.Entry<?, ?> entry : enchantMap.entrySet()) {
                    if (!String.valueOf(entry.getKey()).matches("[a-z_]+") || !(entry.getValue() instanceof Integer)) {
                        errors.add(where + ": encantamiento '" + entry.getKey() + ": " + entry.getValue() + "' inválido");
                    }
                }
            }
        }
        Object potion = map.get("potion");
        if (potion != null && !String.valueOf(potion).matches("[A-Za-z_]+")) {
            errors.add(where + ": poción '" + potion + "' inválida");
        }
        Object name = map.get("name");
        if (name != null) {
            miniMessage(where + ".name", String.valueOf(name));
        }
    }

    private static void finish() {
        for (String warning : warnings) {
            System.out.println("AVISO  " + warning);
        }
        for (String error : errors) {
            System.out.println("ERROR  " + error);
        }
        if (!errors.isEmpty()) {
            System.out.println("VALIDACIÓN FALLIDA: " + errors.size() + " error(es)");
            System.exit(1);
        }
        System.out.println("YAML OK: config.yml, combat.yml, streaks.yml, duels.yml, events.yml, clans.yml, plugin.yml");
    }
}
