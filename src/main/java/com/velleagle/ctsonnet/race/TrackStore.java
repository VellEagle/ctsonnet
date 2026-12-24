package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.platform.McRaceServer;
import com.velleagle.ctsonnet.CTSonnetConfig;
import com.velleagle.ctsonnet.ai.CourseSurvey;
import com.velleagle.ctsonnet.ai.Gate;
import com.velleagle.ctsonnet.ai.GateWatch;
import com.velleagle.ctsonnet.ai.RacingLine;
import com.velleagle.ctsonnet.ai.RoadGraph;
import com.velleagle.ctsonnet.ai.RoadKinds;
import com.velleagle.ctsonnet.ai.Track;
import com.velleagle.ctsonnet.world.CourseEditor;
import com.velleagle.ctsonnet.world.CourseReader;
import com.velleagle.ctsonnet.world.WorldRoadProbe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * コースごとのレーシングラインを作って覚えておく。
 *
 * <p>ラインの置き方（コースのゲート）が変わっていれば、次に使うときに作り直す。
 * 路面のブロックを積み直したときは {@code /ctsonnet line build} で作り直す。</p>
 */
public final class TrackStore {

    /** 路面の端から空けておく距離 [m]。車の半幅（約 1m）＋余裕。 */
    private static final double LINE_MARGIN = 1.6;

    private static final Map<String, RaceTrack> TRACKS = new HashMap<>();

    private TrackStore() {
    }

    private static String key(ServerLevel level, String course) {
        return McRaceServer.dimension(level.dimension()) + "|" + course;
    }

    /** 覚えているラインを返す。無い・古ければ作る。 */
    public static RaceTrack get(ServerLevel level, String course) {
        RaceTrack known = TRACKS.get(key(level, course));
        Optional<List<Gate>> gates = CourseReader.gates(level, course);
        if (gates.isEmpty()) {
            throw new RoadGraph.BuildException("ctsonnet.error.no_course", course);
        }
        if (known != null && known.fingerprint() == CourseReader.fingerprint(gates.get())) {
            return known;
        }
        return build(level, course);
    }

    /** 覚えているラインがあれば返す（作らない）。 */
    public static RaceTrack peek(ServerLevel level, String course) {
        return TRACKS.get(key(level, course));
    }

    /** 作り直す。サーバーのメインスレッドで呼ぶこと（ブロックを読むため）。 */
    public static RaceTrack build(ServerLevel level, String course) {
        long start = System.currentTimeMillis();
        List<Gate> gates = CourseReader.gates(level, course)
                .orElseThrow(() -> new RoadGraph.BuildException("ctsonnet.error.no_course", course));
        return keep(level, course, gates, read(level, gates), start);
    }

    private static RoadKinds.Built<Block> read(ServerLevel level, List<Gate> gates) {
        return new RoadKinds<>(new WorldRoadProbe(level), gates).build(
                CTSonnetConfig.SCAN_RADIUS.get(), CTSonnetConfig.MAX_ROAD_BLOCKS.get(), TrackStore::name);
    }

    private static RaceTrack keep(ServerLevel level, String course, List<Gate> gates, RoadKinds.Built<Block> road,
                                  long start) {
        Track track = road.track();
        double[] optimal = RacingLine.optimize(track, LINE_MARGIN);
        RaceTrack built = new RaceTrack(course, McRaceServer.dimension(level.dimension()), track,
                GateWatch.indices(track, gates), optimal, CourseReader.fingerprint(gates),
                road.road().stream().map(TrackStore::name).toList(), System.currentTimeMillis() - start);
        TRACKS.put(key(level, course), built);
        return built;
    }

    /** 自動で置いたチェックポイント。 */
    public record Checkpoints(RaceTrack track, int count, boolean recordsCleared) {
    }

    /**
     * チェックポイントを置き換えて、ラインも作り直す。スタートラインは動かさない。
     *
     * @param gates  スタートラインと、新しいチェックポイント
     * @param wanted 選ばれた道順。<b>置き換える前に、このチェックポイントで本当に同じ道順になることを確かめる</b>
     *               （だめなら、元のコースのまま残す）
     */
    static Checkpoints placeCheckpoints(ServerLevel level, String course, List<Gate> gates, Track wanted) {
        long start = System.currentTimeMillis();
        RoadKinds.Built<Block> road = read(level, gates);
        if (!CourseSurvey.follows(wanted, road.track())) {
            throw new RoadGraph.BuildException("ctsonnet.error.search_again");
        }
        boolean cleared = CourseEditor.replaceCheckpoints(level, course, gates.subList(1, gates.size()));
        List<Gate> placed = CourseReader.gates(level, course).orElse(gates);
        return new Checkpoints(keep(level, course, placed, road, start), gates.size() - 1, cleared);
    }

    static String name(Block block) {
        var id = BuiltInRegistries.BLOCK.getKey(block);
        return id == null ? block.toString() : id.toString();
    }

    public static void clear() {
        TRACKS.clear();
    }
}
