package dev.privalo.pvp.clan;

import java.util.Locale;

/** Clan ranks, highest first. */
public enum ClanRole {
    LEADER(3), OFFICER(2), MEMBER(1);

    private final int weight;

    ClanRole(int weight) {
        this.weight = weight;
    }

    public int weight() {
        return weight;
    }

    public boolean atLeast(ClanRole other) {
        return weight >= other.weight;
    }

    public static ClanRole parse(String text) {
        if (text == null) {
            return MEMBER;
        }
        try {
            return valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return MEMBER;
        }
    }
}
