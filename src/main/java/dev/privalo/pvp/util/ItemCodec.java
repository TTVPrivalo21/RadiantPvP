package dev.privalo.pvp.util;

import org.bukkit.inventory.ItemStack;

import java.util.Base64;
import java.util.logging.Logger;

/** ItemStack ⇄ text (Paper's version-aware byte format, Base64) for the clan chest and banner. */
public final class ItemCodec {

    private ItemCodec() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    public static String encode(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return "";
        }
        return Base64.getEncoder().encodeToString(item.serializeAsBytes());
    }

    /** Null for empty or unreadable data (logged once per call). */
    public static ItemStack decode(String data, Logger logger) {
        if (data == null || data.isBlank()) {
            return null;
        }
        try {
            return ItemStack.deserializeBytes(Base64.getDecoder().decode(data.trim()));
        } catch (RuntimeException ex) {
            logger.warning("No se pudo leer un ítem guardado: " + ex.getMessage());
            return null;
        }
    }

    /** Slots joined by ';' (empty slots stay as empty strings). */
    public static String encodeAll(ItemStack[] items) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                out.append(';');
            }
            out.append(encode(items[i]));
        }
        return out.toString();
    }

    public static ItemStack[] decodeAll(String data, int size, Logger logger) {
        ItemStack[] items = new ItemStack[size];
        if (data == null || data.isEmpty()) {
            return items;
        }
        String[] parts = data.split(";", -1);
        for (int i = 0; i < parts.length && i < size; i++) {
            items[i] = decode(parts[i], logger);
        }
        return items;
    }

    /** Number of slots stored in encoded data (to keep items when the chest is smaller than the data). */
    public static int slots(String data) {
        return data == null || data.isEmpty() ? 0 : data.split(";", -1).length;
    }
}
