package com.velleagle.ctsonnet.race;

import com.jdmmc.kurumamod.car.CarCore;
import com.jdmmc.kurumamod.entity.CarEntity;
import com.jdmmc.kurumamod.item.CarSpawnItem;
import com.jdmmc.kurumamod.physics.CarInput;
import com.jdmmc.kurumamod.physics.CarSpec;
import com.jdmmc.kurumamod.physics.CarState;
import com.jdmmc.kurumamod.surface.RoadSurface;
import com.jdmmc.kurumamod.tuning.Regulation;
import com.velleagle.ctsonnet.CTSonnet;
import com.velleagle.ctsonnet.CTSonnetConfig;
import com.velleagle.ctsonnet.ai.AiDriver;
import com.velleagle.ctsonnet.ai.CarCapability;
import com.velleagle.ctsonnet.ai.DrivingLine;
import com.velleagle.ctsonnet.ai.Opponent;
import com.velleagle.ctsonnet.ai.Personality;
import com.velleagle.ctsonnet.ai.Track;
import com.velleagle.ctsonnet.platform.Mc;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * AI が運転している車をまとめて動かす。サーバーのティックの頭で、全台ぶんの操作を決めて渡す。
 *
 * <p>Kuruma は、誰も乗っていない車の物理をサーバーで解く。その車に毎ティック操作を渡すと、
 * プレイヤーが運転するのと同じ物理でその車が走る。</p>
 */
public final class AiManager {

    /** 1 つのレースに出せる AI の数。 */
    public static final int MAX_RACE_AIS = 31;

    /** AI の車の印（エンティティの保存データに書く）。 */
    public static final String TAG = "ctsonnet_ai";

    /**
     * 合図待ちの間の操作。<b>ブレーキではなくサイドブレーキで止めておく</b>——Kuruma のオートマは、
     * 止まっているときにブレーキを踏むとバックに入って下がっていく。
     */
    private static final CarInput HOLD = AiDriver.hold();

    private static final Map<UUID, AiRacer> RACERS = new LinkedHashMap<>();
    private static final List<LineViewer> VIEWERS = new ArrayList<>();
    private static final Random RANDOM = new Random();
    private static long ticks;
    /** 並べた車がワールドに現れるのを待つ長さ（30 秒）。 */
    private static final int ARRIVE_TICKS = 600;

    private record LineViewer(UUID player, ResourceKey<Level> dimension, String course, long until) {
    }

    private AiManager() {
    }

    public static boolean isManaged(UUID id) {
        return RACERS.containsKey(id);
    }

    public static List<AiRacer> racers() {
        return new ArrayList<>(RACERS.values());
    }

    // ------------------------------------------------------------------
    // 出す・消す・走らせる
    // ------------------------------------------------------------------

    /**
     * コースのスタートラインの後ろに、AI の車を並べる（2 列の千鳥）。そのコースに AI がもういれば、その後ろに足す。
     *
     * @param templates 1 台ごとの車のアイテム（設定ごと）。空のアイテムは既定の車
     * @return 出した AI
     */
    public static List<AiRacer> spawn(ServerLevel level, String course, List<ItemStack> templates, double difficulty) {
        int existing = 0;
        for (AiRacer racer : RACERS.values()) {
            if (racer.course.equals(course) && racer.dimension.equals(level.dimension())) {
                existing++;
            }
        }
        return spawnAt(level, course, templates, difficulty, existing);
    }

    /**
     * グリッドの firstSlot 番目から、AI の車を並べる（0 番がスタートラインにいちばん近い）。
     */
    static List<AiRacer> spawnAt(ServerLevel level, String course, List<ItemStack> templates, double difficulty,
                                 int firstSlot) {
        RaceTrack raceTrack = TrackStore.get(level, course);
        // AI がプレイヤーから遠く離れても止まらないよう、コースのチャンクを読み込んだままにする
        ChunkKeeper.hold(level, raceTrack);
        Track track = raceTrack.track();
        int count = templates.size();
        List<AiRacer> spawned = new ArrayList<>();
        int slot = firstSlot;
        for (int k = 0; k < count; k++) {
            // プレイヤーの車などが既に止まっている枠は飛ばす
            double[] spot = gridSpot(track, slot);
            for (int tries = 0; tries < 64 && occupied(level, spot); tries++) {
                slot++;
                spot = gridSpot(track, slot);
            }
            slot++;
            ItemStack template = templates.get(k);
            CarEntity car = Mc.createCar(level);
            if (car == null) {
                continue;
            }
            if (!template.isEmpty() && template.getItem() instanceof CarSpawnItem) {
                CarSpawnItem.applyTo(car, template);
            }
            Mc.place(car, spot[0], spot[2] + car.getStaticRideHeight(), spot[1], (float) spot[3]);
            Set<String> used = new HashSet<>();
            RACERS.values().forEach(other -> used.add(other.personality.name()));
            String name = DriverNames.pick(used, RANDOM);
            double d = fieldDifficulty(difficulty, k, count);
            Personality personality = Personality.random(name, d, RANDOM.nextLong());
            Mc.markAi(car);
            if (CTSonnetConfig.SHOW_NAMES.get()) {
                car.setCustomName(Component.literal(name).withStyle(ChatFormatting.AQUA));
                car.setCustomNameVisible(true);
            }
            CarSpec spec = car.carCore().spec();
            AiRacer racer = new AiRacer(car.getUUID(), level.dimension(), course, personality, spec,
                    CapabilityStore.request(spec), raceTrack);
            // 先に登録しておく（出した瞬間の「知らない AI の車」の掃除に引っかからないように）
            RACERS.put(car.getUUID(), racer);
            racer.arriving = car;
            if (!level.addFreshEntity(car)) {
                RACERS.remove(car.getUUID());
                continue;
            }
            spawned.add(racer);
        }
        return spawned;
    }

    /** その枠に、もう車が止まっているか。 */
    private static boolean occupied(ServerLevel level, double[] spot) {
        AABB box = new AABB(spot[0] - 2.5, spot[2] - 2.0, spot[1] - 2.5, spot[0] + 2.5, spot[2] + 3.0, spot[1] + 2.5);
        return !level.getEntitiesOfClass(CarEntity.class, box, car -> car.isAlive() && !car.isGhost()).isEmpty();
    }

    /**
     * グリッドの slot 番目の場所 {x, z, 路面の高さ, 向き[度]}。
     * 路面にスタート枠が描かれていれば、前の枠から順に、その枠の中。枠が無い・足りなければ、
     * 2 列の千鳥で、列ごとに 4m ずらす。0 番がスタートラインの 10m 後ろ（枠の続きなら、いちばん後ろの枠の 8m 後ろ）。
     */
    static double[] gridSpot(Track track, int slot) {
        int n = track.size();
        double front = 10.0;
        if (!track.grid.isEmpty()) {
            if (slot < track.grid.size()) {
                double[] box = track.grid.get(slot);
                return spotAt(track, (int) box[0], box[1]);
            }
            slot -= track.grid.size();
            for (double[] box : track.grid) {
                front = Math.max(front, Math.floorMod(-(int) box[0], n) * track.spacing + 8.0);
            }
        }
        int row = slot / 2;
        int column = slot % 2;
        double back = front + row * 8.0 + column * 4.0;
        int idx = Math.floorMod(-(int) Math.round(back / track.spacing), n);
        double half = Math.min(track.widthLeft[idx], track.widthRight[idx]);
        double side = (column == 0 ? -1.0 : 1.0) * Math.min(2.2, Math.max(0.0, half - 1.3));
        return spotAt(track, idx, side);
    }

    private static double[] spotAt(Track track, int idx, double side) {
        return new double[]{track.x[idx] + track.rightX[idx] * side, track.z[idx] + track.rightZ[idx] * side,
                track.y[idx], Math.toDegrees(headingAt(track, idx))};
    }

    /**
     * 並べる 1 台ごとの強さ。<b>グリッドの前ほど少し遅く、後ろほど少し速くする</b>（速い車が後ろから
     * 追い上げてくる形にすると、自然に抜き合いが起きる）。幅は 0.12 と小さめにして、集団がばらけすぎないようにする。
     */
    private static double fieldDifficulty(double difficulty, int k, int count) {
        double t = count <= 1 ? 0.5 : (double) k / (count - 1);
        double d = difficulty - FIELD_SPREAD * 0.6 + FIELD_SPREAD * t + RANDOM.nextGaussian() * 0.03;
        return Math.max(0.0, Math.min(1.0, d));
    }

    /** グリッドの前と後ろでの強さの差。 */
    private static final double FIELD_SPREAD = 0.12;

    // ------------------------------------------------------------------
    // Kuruma のレースに出る
    // ------------------------------------------------------------------

    /** Kuruma のレースへのエントリーの結果。 */
    public record RaceEntry(String course, int joined) {
    }

    /**
     * そのワールドで受付中の Kuruma のレースに、AI をエントリーさせる。
     * AI はコースのスタートラインの後ろに並び、Kuruma のスタート信号に合わせて走り出す。
     *
     * @return 受付中のレースが無ければ null
     */
    public static RaceEntry joinKurumaRace(ServerLevel level, List<ItemStack> templates, double difficulty) {
        String course = KurumaLink.openCourse(level);
        if (course == null) {
            return null;
        }
        List<AiRacer> ais = spawn(level, course, templates, difficulty);
        int joined = 0;
        for (AiRacer racer : ais) {
            if (KurumaLink.join(level, racer)) {
                joined++;
            } else {
                // エントリーできなかった（信号が点いた後など）。並べた車は片付ける
                Entity car = racer.car(level);
                if (car != null) {
                    car.discard();
                }
                RACERS.remove(racer.carId);
            }
        }
        return new RaceEntry(course, joined);
    }

    /** 合図を出す（course が null なら全コース）。走らせた台数。 */
    public static int go(ServerLevel level, String course) {
        int count = 0;
        for (AiRacer racer : RACERS.values()) {
            if (matches(racer, level, course)) {
                racer.holding = false;
                count++;
            }
        }
        return count;
    }

    /** 止めて待たせる。 */
    public static int hold(ServerLevel level, String course) {
        int count = 0;
        for (AiRacer racer : RACERS.values()) {
            if (matches(racer, level, course)) {
                racer.holding = true;
                count++;
            }
        }
        return count;
    }

    /** AI の車を消す。 */
    public static int remove(MinecraftServer server, ServerLevel level, String course) {
        int count = 0;
        Iterator<AiRacer> it = RACERS.values().iterator();
        while (it.hasNext()) {
            AiRacer racer = it.next();
            if (level != null && !matches(racer, level, course)) {
                continue;
            }
            // Kuruma のレースに出ていれば、先に抜けさせる（名簿に残ったままにしない）
            KurumaLink.leave(racer.carId);
            ServerLevel where = server.getLevel(racer.dimension);
            if (where != null) {
                Entity entity = racer.car(where);
                if (entity != null) {
                    entity.discard();
                }
            }
            it.remove();
            count++;
        }
        return count;
    }

    /** Kuruma のレースに出ている AI（そのワールドの）を抜けさせて片付ける。 */
    public static int removeRaceAis(MinecraftServer server, ServerLevel level) {
        int count = 0;
        Iterator<AiRacer> it = RACERS.values().iterator();
        while (it.hasNext()) {
            AiRacer racer = it.next();
            if (!racer.dimension.equals(level.dimension()) || !KurumaLink.isAi(racer.carId)) {
                continue;
            }
            KurumaLink.leave(racer.carId);
            Entity entity = racer.car(level);
            if (entity != null) {
                entity.discard();
            }
            it.remove();
            count++;
        }
        return count;
    }

    private static boolean matches(AiRacer racer, ServerLevel level, String course) {
        return racer.dimension.equals(level.dimension()) && (course == null || racer.course.equals(course));
    }

    /** サーバーのティックの頭で呼ぶ。 */
    public static void tick(MinecraftServer server) {
        ticks++;
        // Kuruma のレースに出ている AI の、集団をまとめるための速さの調整を先に決めておく
        KurumaLink.tick(server);
        Iterator<AiRacer> it = RACERS.values().iterator();
        while (it.hasNext()) {
            AiRacer racer = it.next();
            ServerLevel level = server.getLevel(racer.dimension);
            if (level == null) {
                KurumaLink.leave(racer.carId);
                it.remove();
                continue;
            }
            Entity entity = level.getEntity(racer.carId);
            if (entity != null) {
                racer.arriving = null;
            } else if (racer.car(level) != null && racer.arrivingTicks++ < ARRIVE_TICKS) {
                // 並べたばかりで、グリッドのチャンクをまだ読み込んでいる。現れるまで待つ
                continue;
            }
            if (!(entity instanceof CarEntity car) || !car.isAlive()) {
                // 消された、または読み込み範囲の外へ出て片付けられた
                if (racer.arriving != null) {
                    racer.arriving.discard();
                }
                KurumaLink.leave(racer.carId);
                it.remove();
                continue;
            }
            AiRacePlayer entry = KurumaLink.racing(racer.carId);
            if (entry != null && entry.dropped()) {
                // 決まりに合わず、信号の前に観戦へ回された。グリッドをふさがないよう片付ける
                KurumaLink.leave(racer.carId);
                car.discard();
                it.remove();
                continue;
            }
            if (entry != null && raceLeftovers(level, car, entry)) {
                // レースが終わってしばらくたった。コマンドを知らなくても、車が残らないようにする
                KurumaLink.leave(racer.carId);
                car.discard();
                it.remove();
                continue;
            }
            if (entry != null && !entry.started() && ticks % 20 == 0) {
                obeyAssistRules(car, racer, entry);
            }
            // 乗り捨てとして消されないように、放置の数えを毎ティック戻す
            car.carCore().tickAbandoned(1, true);
            if (car.getControllingPassenger() != null) {
                // プレイヤーが運転席に座った。その間は AI は手を出さない
                racer.troubleTicks = 0;
                continue;
            }
            switchHeadlights(level, car, racer);
            if (racer.driver == null && racer.capability.isDone()) {
                try {
                    CarCapability cap = racer.capability.join();
                    racer.driver = new AiDriver(racer.spec, cap, racer.track.track(), racer.track.optimal(),
                            racer.personality);
                } catch (RuntimeException e) {
                    CTSonnet.LOGGER.error("CT Sonnet: could not measure the car for {}", racer.personality.name(), e);
                    KurumaLink.leave(racer.carId);
                    car.discard();
                    it.remove();
                    continue;
                }
            }
            if (racer.driver == null || racer.holding) {
                car.setDriverInput(HOLD);
                continue;
            }
            double wet = wetness(car);
            racer.driver.setSurfaceGrip(1.0 - (1.0 - CTSonnetConfig.WET_GRIP.get()) * wet, WET_FADES ? wet : 0.0);
            CarState state = car.carCore().state();
            CarInput input = racer.driver.drive(state, car.getX(), car.getZ(), opponents(level, car));
            car.setDriverInput(input);
            if (entry != null && entry.started() && !entry.finished() && racer.gates.missed(racer.driver.index())) {
                // チェックポイントを取りこぼした。このまま走ると 1 周まるごと数えられないので、すぐ手前へ戻す
                racer.troubleTicks = 0;
                respawn(level, car, racer, racer.gates.returnIndex());
            } else {
                watchTrouble(level, car, racer, state);
            }
        }
        if (ticks % 10 == 0) {
            showLines(server);
        }
        if (ticks % 20 == 0) {
            // AI のいなくなったコースのチャンクは手放す
            Set<String> inUse = new HashSet<>();
            for (AiRacer racer : RACERS.values()) {
                inUse.add(ChunkKeeper.key(racer.dimension, racer.course));
            }
            ChunkKeeper.releaseUnused(server, inUse);
        }
    }

    /**
     * レースが終わって（または取りやめになって）から決まった時間がたち、片付けてよい車か。
     * 誰かが乗っている間は待つ。{@code /ctsonnet spawn} で出した車（レースに出ていない）は対象にしない。
     */
    private static boolean raceLeftovers(ServerLevel level, CarEntity car, AiRacePlayer entry) {
        int seconds = CTSonnetConfig.REMOVE_AFTER_RACE_SECONDS.get();
        if (entry.overSince() < 0) {
            // ふつうはリザルトの知らせで分かる。リザルトの出ない終わり方（中止・全員リタイア）はここで気づく
            if (entry.raceOver() || ticks % 10 == 0 && !KurumaLink.raceAlive(level)) {
                entry.markOver(ticks);
            }
            return false;
        }
        return seconds > 0 && ticks - entry.overSince() >= seconds * 20L && !car.isVehicle();
    }

    /**
     * Kuruma が見ている、その車の足元の濡れ具合（0〜1）。雨がやんだあとや、トンネルに入った直後は、しばらく濡れたまま。
     * 変わるたびに走りの計画を作り直すので、0.25 刻みに丸める（少し多めに見る）。
     */
    private static double wetness(CarEntity car) {
        return Math.max(0.0, Math.ceil(car.carCore().getRenderWetness() * 4.0 - 0.2) / 4.0);
    }

    /** 濡れた舗装が、速いほど滑るか。Kuruma 2.4.0 からの仕組みなので、その計算があるかで見分ける。 */
    private static final boolean WET_FADES = wetFades();

    private static boolean wetFades() {
        try {
            RoadSurface.class.getMethod("gripScale", double.class, double.class);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** 空がこの暗さになったら点け、これより 1 段明るくなったら消す（夕方の 18 時半ごろと朝の 5 時半ごろ。雷雨の間も点く）。 */
    private static final int DARK = 4;

    /** 暗くなったらヘッドライトを点け、明るくなったら消す。 */
    private static void switchHeadlights(ServerLevel level, CarEntity car, AiRacer racer) {
        boolean lit = car.carCore().headlightsOn();
        boolean on = switch (CTSonnetConfig.HEADLIGHTS.get()) {
            case ON -> true;
            case OFF -> false;
            case AUTO -> level.getSkyDarken() >= (lit ? DARK - 1 : DARK);
        };
        if (on == lit) {
            racer.headlightWait = -1;
            return;
        }
        if (racer.headlightWait < 0) {
            // 全車がいっせいに点くと機械的に見えるので、1 台ごとに 0〜4 秒ずらす。並べたばかりの車はすぐ点ける
            racer.headlightWait = car.tickCount < 40 ? 0 : RANDOM.nextInt(80);
        }
        if (racer.headlightWait-- == 0) {
            car.setHeadlights(on);
        }
    }

    /**
     * レースの決まりで TCS・ABS が禁止なら、AI の車のそれを切る（切らないと、決まりに合わない車として外される）。
     * AI は自分でアクセルとブレーキを加減できるので、無くても走れる。
     */
    private static void obeyAssistRules(CarEntity car, AiRacer racer, AiRacePlayer entry) {
        Regulation rules = KurumaLink.rules(entry);
        if (rules == null) {
            return;
        }
        CarSpec base = car.carCore().baseSpec();
        boolean noTraction = !rules.tractionControl() && base.tractionControl() > 0.0;
        boolean noAbs = !rules.abs() && base.abs() > 0.0;
        if (!noTraction && !noAbs) {
            return;
        }
        CarSpec.Builder changed = base.toBuilder();
        if (noTraction) {
            changed.tractionControl(0.0);
        }
        if (noAbs) {
            changed.abs(0.0);
        }
        car.setSpec(changed.build());
        CarSpec spec = car.carCore().spec();
        racer.retune(spec, CapabilityStore.request(spec));
    }

    /** まわりの車（ゴーストは除く）。 */
    private static List<Opponent> opponents(ServerLevel level, CarEntity self) {
        AABB box = self.getBoundingBox().inflate(90.0, 6.0, 90.0);
        List<Opponent> list = new ArrayList<>();
        for (CarEntity other : level.getEntitiesOfClass(CarEntity.class, box,
                o -> o != self && o.isAlive() && !o.isGhost())) {
            CarCore core = other.carCore();
            list.add(new Opponent(other.getX(), other.getZ(), other.getY(),
                    core.worldVelocityX(), core.worldVelocityZ(), Math.toRadians(other.getYRot()),
                    core.spec().wheelBase() + 1.4));
        }
        return list;
    }

    /** 止まったまま・コースから大きく外れたまま・ひっくり返ったままなら、コースへ戻す。 */
    private static void watchTrouble(ServerLevel level, CarEntity car, AiRacer racer, CarState state) {
        AiDriver driver = racer.driver;
        double speed = Math.hypot(state.forwardSpeed, state.lateralSpeed);
        boolean stuck = speed < 1.0 && driver.targetSpeed() > 4.0;
        boolean lost = Math.abs(driver.lateralError()) > 15.0;
        boolean flipped = state.overturnedSeconds > 1.5;
        boolean fell = car.getY() < driver.line().y[driver.index()] - 12.0;
        int limit = (int) Math.round(CTSonnetConfig.RESPAWN_SECONDS.get() * 20.0);
        if (fell) {
            racer.troubleTicks = limit + 1;
        } else if (stuck || lost || flipped) {
            racer.troubleTicks++;
        } else {
            racer.troubleTicks = Math.max(0, racer.troubleTicks - 2);
        }
        if (racer.troubleTicks > limit) {
            racer.troubleTicks = 0;
            // 次のチェックポイントを越えた先には戻さない（越えると、その周が数えられなくなる）
            int back = Math.floorMod(driver.index() - 15, driver.line().size());
            AiRacePlayer entry = KurumaLink.racing(racer.carId);
            boolean racing = entry != null && entry.started() && !entry.finished();
            respawn(level, car, racer, racing ? racer.gates.clampReturn(back) : back);
        }
    }

    /** 線の上の点 {@code from}（ふさがっていれば、その手前の空いているところ）へ置き直す。 */
    private static void respawn(ServerLevel level, CarEntity car, AiRacer racer, int from) {
        AiDriver driver = racer.driver;
        DrivingLine line = driver.line();
        int n = line.size();
        int idx = from;
        for (int tries = 0; tries < 6; tries++) {
            AABB spot = new AABB(line.x[idx] - 3, line.y[idx] - 2, line.z[idx] - 3,
                    line.x[idx] + 3, line.y[idx] + 3, line.z[idx] + 3);
            if (level.getEntitiesOfClass(CarEntity.class, spot, o -> o != car && !o.isGhost()).isEmpty()) {
                break;
            }
            idx = Math.floorMod(idx - 8, n);
        }
        double heading = line.heading[idx];
        Mc.place(car, line.x[idx], line.y[idx] + car.getStaticRideHeight(), line.z[idx],
                (float) Math.toDegrees(heading));
        car.setDeltaMovement(Vec3.ZERO);
        CarState s = car.carCore().state();
        // 止まった状態で置くと後ろの車の壁になるので、少し転がしておく
        s.forwardSpeed = RETURN_SPEED;
        s.lateralSpeed = 0.0;
        s.yawRate = 0.0;
        s.yaw = heading;
        s.steerAngle = 0.0;
        s.gear = 1;
        s.verticalSpeed = 0.0;
        s.pitch = 0.0;
        s.pitchRate = 0.0;
        s.roll = 0.0;
        s.rollRate = 0.0;
        s.overturnedSeconds = 0.0;
        s.height = car.getY();
        Arrays.fill(s.wheelAngularVelocity, RETURN_SPEED / racer.spec.wheelRadius());
        driver.relocate();
        KurumaLink.moved(racer.carId, car.getX(), car.getZ());
    }

    /** コースへ戻したときの速さ [m/s]（時速 25km ほど）。 */
    private static final double RETURN_SPEED = 7.0;

    private static double headingAt(Track track, int i) {
        int n = track.size();
        int a = Math.floorMod(i - 1, n);
        int b = Math.floorMod(i + 1, n);
        return Math.atan2(-(track.x[b] - track.x[a]), track.z[b] - track.z[a]);
    }

    // ------------------------------------------------------------------
    // ラインの表示
    // ------------------------------------------------------------------

    /** プレイヤーにだけ、レーシングラインと路面の端を粒で見せる。 */
    public static void showLine(ServerPlayer player, String course, int seconds) {
        VIEWERS.removeIf(v -> v.player().equals(player.getUUID()));
        VIEWERS.add(new LineViewer(player.getUUID(), player.level().dimension(), course, ticks + seconds * 20L));
    }

    private static final ParticleOptions LINE_DUST = Mc.dust(1.0F, 0.15F, 0.1F, 1.2F);
    private static final ParticleOptions EDGE_DUST = Mc.dust(0.9F, 0.9F, 0.9F, 0.9F);
    private static final ParticleOptions START_DUST = Mc.dust(0.1F, 1.0F, 0.2F, 1.6F);

    private static void showLines(MinecraftServer server) {
        VIEWERS.removeIf(v -> v.until() < ticks);
        for (LineViewer viewer : VIEWERS) {
            ServerPlayer player = server.getPlayerList().getPlayer(viewer.player());
            if (player == null || !player.level().dimension().equals(viewer.dimension())) {
                continue;
            }
            ServerLevel level = Mc.level(player);
            RaceTrack raceTrack = TrackStore.peek(level, viewer.course());
            if (raceTrack == null) {
                continue;
            }
            Track track = raceTrack.track();
            double[] off = raceTrack.optimal();
            double px = player.getX();
            double pz = player.getZ();
            double range2 = 128.0 * 128.0;
            for (int i = 0; i < track.size(); i += 2) {
                double dx = track.x[i] - px;
                double dz = track.z[i] - pz;
                if (dx * dx + dz * dz > range2) {
                    continue;
                }
                double y = track.y[i] + 0.25;
                double lx = track.x[i] + track.rightX[i] * off[i];
                double lz = track.z[i] + track.rightZ[i] * off[i];
                Mc.particle(level, player, i < 4 ? START_DUST : LINE_DUST, lx, y, lz);
                if (i % 6 == 0) {
                    Mc.particle(level, player, EDGE_DUST,
                            track.x[i] + track.rightX[i] * track.widthRight[i], y,
                            track.z[i] + track.rightZ[i] * track.widthRight[i]);
                    Mc.particle(level, player, EDGE_DUST,
                            track.x[i] - track.rightX[i] * track.widthLeft[i], y,
                            track.z[i] - track.rightZ[i] * track.widthLeft[i]);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 後片付け
    // ------------------------------------------------------------------

    /** サーバーが止まるとき。AI の車は消してから保存させる（次に開いたとき、主のいない車が残らないように）。 */
    public static void shutdown(MinecraftServer server) {
        remove(server, null, null);
        KurumaLink.clear();
        ChunkKeeper.releaseAll(server);
        VIEWERS.clear();
        TrackStore.clear();
        CapabilityStore.clear();
    }
}
