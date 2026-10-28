package dev.aell.voxymapaddon.client.bobby;


import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.BiomeManager;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Чем один мир отличается от другого для карты: сервер (или имя одиночного мира), хеш сида и измерение.
 * Хеш сида сервер присылает каждому клиенту — по нему Bobby раскладывает кэш, по нему же и мы.
 */
public record WorldKey(String server, String host, long seedHash, Identifier dimension) {

    private static Field zoomSeed;

    public static WorldKey of(Minecraft mc, ClientLevel level) {
        String server;
        String host;
        ServerData data = mc.getCurrentServer();
        if (mc.getSingleplayerServer() != null) {
            server = mc.getSingleplayerServer().getWorldData().getLevelName();
            host = server;
        } else if (data != null) {
            server = data.ip;
            host = data.ip.contains(":") ? data.ip.substring(0, data.ip.lastIndexOf(':')) : data.ip;
        } else {
            server = "unknown";
            host = server;
        }
        return new WorldKey(server, host, seedHash(level), level.dimension().identifier());
    }

    public static long seedHash(ClientLevel level) {
        try {
            if (zoomSeed == null) {
                zoomSeed = BiomeManager.class.getDeclaredField("biomeZoomSeed");
                zoomSeed.setAccessible(true);
            }
            return zoomSeed.getLong(level.getBiomeManager());
        } catch (ReflectiveOperationException e) {
            dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.warn("Bobby Map: cannot read seed hash", e);
            return 0L;
        }
    }

    /** Имя, пригодное как папка на любом диске. */
    public static String safe(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            b.append(Character.isLetterOrDigit(c) || c == '.' || c == '-' ? c : '_');
        }
        String r = b.toString();
        return r.isEmpty() ? "_" : r;
    }

    /** Своя папка кэша тайлов этого мира. */
    public Path cacheDir(Path root) {
        return root.resolve(safe(server.toLowerCase(Locale.ROOT)))
                .resolve(Long.toString(seedHash))
                .resolve(safe(dimension.getNamespace()))
                .resolve(safe(dimension.getPath()));
    }

    public String label() {
        return dimension.getPath();
    }
}
