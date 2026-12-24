package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.platform.McRaceServer;
import com.velleagle.ctsonnet.ai.Track;
import com.velleagle.ctsonnet.platform.Mc;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * AI が走っている間、コースにかかるチャンクを読み込んだままにする。
 *
 * <p>マイクラは、プレイヤーから離れたチャンクの中のエンティティを動かさない。コースが
 * プレイヤーのまわりより大きいと、遠い側へ行った AI の車がそこで固まってしまう。</p>
 *
 * <p>使うのはその場限りのチケット（保存されない）。AI がいなくなれば外す。サーバーが落ちても
 * 残らないので、ワールドに「読み込みっぱなしのチャンク」が溜まることはない。</p>
 */
public final class ChunkKeeper {

    /** チケットの強さ。2 で、そのチャンクの中のエンティティ（車）まで動く。 */
    private static final int DISTANCE = 2;

    private record Held(ResourceKey<Level> dimension, Set<Long> chunks) {
    }

    private static final Map<String, Held> HELD = new HashMap<>();

    private ChunkKeeper() {
    }

    static String key(ResourceKey<Level> dimension, String course) {
        return McRaceServer.dimension(dimension) + "|" + course;
    }

    /** コースにかかるチャンクを読み込んだままにする（もうしていれば何もしない）。 */
    public static void hold(ServerLevel level, RaceTrack raceTrack) {
        String key = key(level.dimension(), raceTrack.course());
        if (HELD.containsKey(key)) {
            return;
        }
        Track track = raceTrack.track();
        Set<Long> chunks = new HashSet<>();
        for (int i = 0; i < track.size(); i++) {
            add(chunks, track.x[i], track.z[i]);
            add(chunks, track.x[i] + track.rightX[i] * track.widthRight[i],
                    track.z[i] + track.rightZ[i] * track.widthRight[i]);
            add(chunks, track.x[i] - track.rightX[i] * track.widthLeft[i],
                    track.z[i] - track.rightZ[i] * track.widthLeft[i]);
        }
        for (long packed : chunks) {
            Mc.holdChunk(level, packed, DISTANCE);
        }
        HELD.put(key, new Held(level.dimension(), chunks));
    }

    private static void add(Set<Long> chunks, double x, double z) {
        chunks.add(Mc.chunkKey((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4));
    }

    /** 使っていないコースのチャンクを手放す。 */
    public static void releaseUnused(MinecraftServer server, Set<String> inUse) {
        Iterator<Map.Entry<String, Held>> it = HELD.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Held> entry = it.next();
            if (!inUse.contains(entry.getKey())) {
                release(server, entry.getValue());
                it.remove();
            }
        }
    }

    public static void releaseAll(MinecraftServer server) {
        for (Held held : HELD.values()) {
            release(server, held);
        }
        HELD.clear();
    }

    private static void release(MinecraftServer server, Held held) {
        ServerLevel level = server.getLevel(held.dimension());
        if (level == null) {
            return;
        }
        for (long packed : held.chunks()) {
            Mc.releaseChunk(level, packed, DISTANCE);
        }
    }
}
