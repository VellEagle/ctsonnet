package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.entity.CarEntity;
import com.jdmmc.kurumamod.platform.McRaceServer;
import com.jdmmc.kurumamod.race.RaceEngine;
import com.jdmmc.kurumamod.race.RaceManager;
import com.jdmmc.kurumamod.race.RacePlayer;
import com.jdmmc.kurumamod.tuning.Regulation;
import com.velleagle.ctsonnet.CTSonnet;
import com.velleagle.ctsonnet.CTSonnetConfig;
import com.velleagle.ctsonnet.ai.CatchUp;
import com.velleagle.ctsonnet.ai.LapTracker;
import com.velleagle.ctsonnet.ai.Track;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Kuruma のレース機能とのつなぎ。
 *
 * <ul>
 *   <li>AI を「プレイヤー」として Kuruma に見せる（{@link AiRacePlayer}。Mixin がここを引く）</li>
 *   <li>受付中のレースへ AI をエントリーさせる・抜けさせる</li>
 *   <li>スタートしたら、集団がばらけすぎないよう、AI の速さを少しだけ整える（キャッチアップ）</li>
 * </ul>
 */
public final class KurumaLink {

    /** ゴールした AI のペース。 */
    static final double COOLDOWN_PACE = 0.75;

    /** レースに出ている AI（Kuruma から見たプレイヤー）。キーは AI の車の UUID。 */
    private static final Map<UUID, AiRacePlayer> PLAYERS = new LinkedHashMap<>();
    /** 走っているレースの、集団をまとめるための記録（次元ごと）。 */
    private static final Map<String, LiveRace> LIVE = new HashMap<>();

    private static RaceEngine engine;

    private KurumaLink() {
    }

    // ------------------------------------------------------------------
    // Mixin から呼ばれる
    // ------------------------------------------------------------------

    /** その UUID の AI。いなければ null。 */
    public static RacePlayer find(UUID id) {
        return PLAYERS.get(id);
    }

    /** レースに出ている AI 全員。 */
    public static List<RacePlayer> all() {
        return new ArrayList<>(PLAYERS.values());
    }

    /** その次元にいる AI。 */
    public static List<RacePlayer> inDimension(String dimension) {
        List<RacePlayer> out = new ArrayList<>();
        for (AiRacePlayer player : PLAYERS.values()) {
            if (player.level().dimension().equals(dimension)) {
                out.add(player);
            }
        }
        return out;
    }

    /** AI の UUID か（AI の周回を Kuruma の記録に残さないために使う）。 */
    public static boolean isAi(UUID id) {
        return PLAYERS.containsKey(id);
    }

    // ------------------------------------------------------------------

    /**
     * Kuruma のレースの本体。Kuruma は外から触る口を用意していないので、中の 1 つを直接読む。
     */
    public static RaceEngine engine() {
        if (engine == null) {
            try {
                Field field = RaceManager.class.getDeclaredField("ENGINE");
                field.setAccessible(true);
                engine = (RaceEngine) field.get(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not reach Kuruma's race engine", e);
            }
        }
        return engine;
    }

    /** その次元で受付中のレースのコース名。無ければ null。 */
    public static String openCourse(ServerLevel level) {
        return engine().openCourse(McRaceServer.level(level));
    }

    /** その次元に、受付中・走行中・リザルト表示中のレースがあるか。 */
    static boolean raceAlive(ServerLevel level) {
        return engine().isRacing(McRaceServer.level(level));
    }

    /** AI をエントリーさせる。エントリーできたか。 */
    static boolean join(ServerLevel level, AiRacer racer) {
        AiRacePlayer player = new AiRacePlayer(racer, level);
        PLAYERS.put(racer.carId, player);
        racer.holding = true;
        RaceEngine.JoinResult result = engine().join(player);
        if (result != RaceEngine.JoinResult.JOINED && result != RaceEngine.JoinResult.ALREADY_JOINED) {
            PLAYERS.remove(racer.carId);
            return false;
        }
        return true;
    }

    /** AI をレースから抜けさせる（車を消す前に呼ぶ）。 */
    static void leave(UUID carId) {
        AiRacePlayer player = PLAYERS.get(carId);
        if (player == null) {
            return;
        }
        try {
            engine().leave(player);
        } catch (RuntimeException e) {
            CTSonnet.LOGGER.warn("CT Sonnet: could not withdraw {} from the race", player.name(), e);
        }
        PLAYERS.remove(carId);
    }

    /** AI がレースに出ていれば、そのドライバー。 */
    static AiRacePlayer racing(UUID carId) {
        return PLAYERS.get(carId);
    }

    /** そのプレイヤーが、いるワールドのレースを仕切れるか（主催者。主催者がいなければ OP や参加者）。 */
    public static boolean canManage(ServerPlayer player) {
        return engine().canManage(McRaceServer.player(player));
    }

    /** AI がいま縛られている、レースの決まり。無ければ null。 */
    static Regulation rules(AiRacePlayer player) {
        return engine().restrictionFor(player);
    }

    /** AI の車を置き直した（集団をまとめるための、進みの記録を合わせる）。 */
    static void moved(UUID carId, double x, double z) {
        for (LiveRace race : LIVE.values()) {
            LapTracker tracker = race.trackers.get(carId);
            if (tracker != null) {
                tracker.moved(x, z);
            }
        }
    }

    public static void clear() {
        PLAYERS.clear();
        LIVE.clear();
    }

    // ------------------------------------------------------------------
    // 集団をまとめる（キャッチアップ）
    // ------------------------------------------------------------------

    /** 1 つのレースで、各車がどれだけ進んだか。 */
    private static final class LiveRace {
        final Track track;
        final Map<UUID, LapTracker> trackers = new HashMap<>();

        LiveRace(Track track) {
            this.track = track;
        }
    }

    /** スタートした（AI が消灯を受け取った）。その時点でコースにいる車を数え始める。 */
    static void onStart(ServerLevel level) {
        String dimension = McRaceServer.dimension(level.dimension());
        if (LIVE.containsKey(dimension)) {
            return;
        }
        Track track = null;
        for (AiRacePlayer player : PLAYERS.values()) {
            if (player.level().dimension().equals(dimension)) {
                track = player.racer().track.track();
                break;
            }
        }
        if (track == null) {
            return;
        }
        LiveRace race = new LiveRace(track);
        // AI の車
        for (AiRacePlayer player : PLAYERS.values()) {
            Entity car = level.getEntity(player.racer().carId);
            if (car != null && player.level().dimension().equals(dimension)) {
                LapTracker tracker = new LapTracker(track);
                tracker.start(car.getX(), car.getZ());
                race.trackers.put(car.getUUID(), tracker);
            }
        }
        // プレイヤーが運転している車のうち、コースの上にいるもの
        for (ServerPlayer p : level.players()) {
            if (p.getVehicle() instanceof CarEntity car && car.getControllingPassenger() == p
                    && nearTrack(track, car.getX(), car.getZ())) {
                LapTracker tracker = new LapTracker(track);
                tracker.start(car.getX(), car.getZ());
                race.trackers.put(car.getUUID(), tracker);
            }
        }
        LIVE.put(dimension, race);
    }

    private static boolean nearTrack(Track track, double x, double z) {
        for (int i = 0; i < track.size(); i += 2) {
            double dx = track.x[i] - x;
            double dz = track.z[i] - z;
            if (dx * dx + dz * dz < 30.0 * 30.0) {
                return true;
            }
        }
        return false;
    }

    /** 毎ティック。進みを数えて、AI の速さを整える。 */
    static void tick(MinecraftServer server) {
        double strength = CTSonnetConfig.CATCH_UP.get();
        Iterator<Map.Entry<String, LiveRace>> it = LIVE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, LiveRace> entry = it.next();
            String dimension = entry.getKey();
            LiveRace race = entry.getValue();
            // このレースの AI がまだ走っているか
            boolean anyRunning = false;
            for (AiRacePlayer player : PLAYERS.values()) {
                if (player.level().dimension().equals(dimension) && player.started() && !player.finished()) {
                    anyRunning = true;
                }
            }
            if (!anyRunning) {
                it.remove();
                continue;
            }
            ServerLevel level = null;
            for (ServerLevel l : server.getAllLevels()) {
                if (McRaceServer.dimension(l.dimension()).equals(dimension)) {
                    level = l;
                }
            }
            if (level == null) {
                it.remove();
                continue;
            }
            // 進み
            List<UUID> ids = new ArrayList<>();
            Map<UUID, Double> distance = new HashMap<>();
            Map<UUID, Double> speed = new HashMap<>();
            for (Map.Entry<UUID, LapTracker> t : race.trackers.entrySet()) {
                Entity car = level.getEntity(t.getKey());
                if (!(car instanceof CarEntity ce) || !car.isAlive()) {
                    continue;
                }
                ids.add(t.getKey());
                distance.put(t.getKey(), t.getValue().update(car.getX(), car.getZ()));
                speed.put(t.getKey(), Math.max(10.0, Math.hypot(ce.carCore().worldVelocityX(),
                        ce.carCore().worldVelocityZ())));
            }
            ids.sort((a, b) -> Double.compare(distance.get(b), distance.get(a)));
            for (int r = 0; r < ids.size(); r++) {
                AiRacePlayer player = PLAYERS.get(ids.get(r));
                if (player == null || player.finished() || player.racer().driver == null) {
                    continue;
                }
                double v = speed.get(ids.get(r));
                double gapAhead = r == 0 ? -1.0 : (distance.get(ids.get(r - 1)) - distance.get(ids.get(r))) / v;
                double gapBehind = r == ids.size() - 1 ? -1.0
                        : (distance.get(ids.get(r)) - distance.get(ids.get(r + 1))) / v;
                player.racer().driver.setPaceScale(CatchUp.scale(gapAhead, gapBehind, strength));
            }
        }
    }
}
