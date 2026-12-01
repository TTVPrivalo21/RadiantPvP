package dev.privalo.pvp.clan;

import java.util.Locale;

/** Per-clan switches, configured in clans.yml → flags.&lt;key&gt; (default, min-role, material, name, description). */
public enum ClanFlag {
    FRIENDLY_FIRE("friendly-fire"),
    ALLY_FIRE("ally-fire"),
    OPEN_JOIN("open-join"),
    JOIN_QUIT_ALERTS("member-join-quit-alerts"),
    OFFICERS_ONLY_CHEST("officers-only-chest"),
    MEMBERS_CLAN_HOME("members-clan-home");

    private final String key;

    ClanFlag(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    /** By YAML key ("ally-fire") or enum name ("ALLY_FIRE"); null when unknown. */
    public static ClanFlag parse(String text) {
        if (text == null) {
            return null;
        }
        String lower = text.trim().toLowerCase(Locale.ROOT);
        for (ClanFlag flag : values()) {
            if (flag.key.equals(lower) || flag.name().equalsIgnoreCase(lower)) {
                return flag;
            }
        }
        return null;
    }
}
