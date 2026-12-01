package dev.privalo.pvp.duel;

import org.bukkit.Location;

import java.util.ArrayList;
import java.util.List;

/** A duel arena: named list of spawn points; only one duel uses it at a time. */
public final class Arena {

    private final String name;
    private final List<Location> spawns = new ArrayList<>();
    private boolean inUse;

    public Arena(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }

    public List<Location> spawns() {
        return spawns;
    }

    public boolean inUse() {
        return inUse;
    }

    public void inUse(boolean inUse) {
        this.inUse = inUse;
    }
}
