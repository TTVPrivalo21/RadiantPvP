package dev.privalo.pvp.util;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

/** Messages from config.yml → messages.* with %placeholder% replacement. */
public final class Messages {

    private ConfigurationSection section;
    private String prefix = "";

    public void load(FileConfiguration config) {
        section = config.getConfigurationSection("messages");
        prefix = section == null ? "" : section.getString("prefix", "");
    }

    /** Raw template, or the key itself when missing (jar defaults are consulted first). */
    public String raw(String key) {
        if (section == null) {
            return key;
        }
        String value = section.getString(key);
        return value == null ? key : value;
    }

    public static String apply(String template, String... kv) {
        String out = template;
        for (int i = 0; i + 1 < kv.length; i += 2) {
            out = out.replace("%" + kv[i] + "%", kv[i + 1] == null ? "" : kv[i + 1]);
        }
        return out;
    }

    public void send(CommandSender sender, String key, String... kv) {
        sendTemplate(sender, raw(key), kv);
    }

    /** Sends a template with the prefix; empty templates are skipped, multi-line ones are split. */
    public void sendTemplate(CommandSender sender, String template, String... kv) {
        if (sender == null || template == null || template.isEmpty()) {
            return;
        }
        for (String line : apply(template, kv).split("\n")) {
            sender.sendMessage(Text.parse(prefix + line));
        }
    }

    /** Same as {@link #send} but without the prefix (multi-line panels). */
    public void sendPlain(CommandSender sender, String key, String... kv) {
        String template = raw(key);
        if (sender == null || template.isEmpty()) {
            return;
        }
        for (String line : apply(template, kv).split("\n")) {
            sender.sendMessage(Text.parse(line));
        }
    }

    public void broadcast(String key, String... kv) {
        broadcastTemplate(raw(key), kv);
    }

    public void broadcastTemplate(String template, String... kv) {
        if (template == null || template.isEmpty()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            sendTemplate(player, template, kv);
        }
        sendTemplate(Bukkit.getConsoleSender(), template, kv);
    }

    public void sendBar(Player player, String key, String... kv) {
        String template = raw(key);
        if (!template.isEmpty()) {
            player.sendActionBar(Text.parse(apply(template, kv)));
        }
    }
}
