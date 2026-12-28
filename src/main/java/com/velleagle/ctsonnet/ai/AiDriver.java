package com.velleagle.ctsonnet.ai;

import com.jdmmc.kurumamod.physics.CarInput;
import com.jdmmc.kurumamod.physics.CarSpec;
import com.jdmmc.kurumamod.physics.CarState;
import com.jdmmc.kurumamod.physics.Wheel;

import java.util.List;
import java.util.Random;

/**
 * AI ドライバー本体。毎ティック、車の状態を見てアクセル・ブレーキ・ハンドルを決める。
 *
 * <p>プレイヤーと同じ {@link CarInput} を作って渡すだけなので、車は Kuruma の物理そのままで動く。
 * ハンドルは「直結」（補助なし）で渡し、切りすぎの抑えやカウンターはこのクラスが自分で行う。</p>
 *
 * <h2>やっていること</h2>
 * <ul>
 *   <li><b>ハンドル</b> … 少し先の線上の点を狙う（ピュアパーシュート）。車が横に滑っていれば
 *       進んでいる向きを基準にするので、後ろが出れば自然にカウンターが当たる。前輪が滑りすぎる
 *       角度までは切らない。</li>
 *   <li><b>アクセルとブレーキ</b> … 目標速度（{@link SpeedProfile}）に合わせる。先の目標速度まで
 *       落とすのに要る減速を見て、ブレーキを踏み始める。後輪が滑りだしたらアクセルを戻す。</li>
 *   <li><b>個性</b> … 人ごとにラインの取り方・攻め方が違い、周ごとにも少しばらつく。</li>
 *   <li><b>学習</b> … はみ出しそうになった区間は次の周から少し控えめに、きれいに走れた区間は
 *       少しずつ攻める。</li>
 *   <li><b>まわりの車</b> … 前に遅い車がいれば、空いている側へラインをずらして抜く。
 *       抜けなければ後ろにつく。</li>
 * </ul>
 */
public final class AiDriver {

    /** これより遅ければ「止まっている」とみなし、ブレーキの代わりにサイドブレーキを使う [m/s]。 */
    private static final double STOPPED_SPEED = 1.0;

    /** 追い抜きでラインから横へずれる最大 [m]。 */
    private static final double MAX_PASS_SHIFT = 4.5;
    /** コーナーの手前・最中に、ずれたまま走ってよい最大 [m]。 */
    private static final double MAX_HELD_SHIFT = 1.5;

    /** きついコーナーに、ラインよりイン側へずれたまま入ってよい最大 [m]。 */
    private static final double MAX_TIGHT_INSIDE = 0.5;
    /** きついコーナーの頂点を、内側から離す最大 [m]。 */
    private static final double MAX_APEX_ROOM = 3.0;

    /** 周が変わったとき、前の周の目標速度を引き継ぐ距離 [m]。 */
    private static final double CARRY_OVER = 250.0;

    /** 目標速度の上乗せの上限。タイヤの横グリップの限界で走る速さを 1 とする。 */
    private static final double MAX_SCALE = 1.0;
    /** ミスをしたコーナーで、その上限を超えてよいぶん。 */
    private static final double MISTAKE_OVER = 0.015;

    /** ずらして走るとき、道の端から空ける余裕 [m]（車体の幅とは別）。 */
    private static final double SHIFT_MARGIN = 0.4;
    /** 狭くなる所の手前で、ずらしを戻す速さ [m/s] と、何秒先まで見るか。 */
    private static final double RETURN_RATE = 1.0;
    private static final double RETURN_TIME = 5.0;
    /** ハンドルの積み上げを、速さの 2 乗に比例して忘れる強さ（時速 180km で 1 ティックに 1 割）。 */
    private static final double TRIM_FADE = 0.1 / (50.0 * 50.0);
    /** 計画した減速の、どこまで必要になったら踏み始めるか。小さいほど早めに踏む。 */
    private static final double BRAKE_START = 0.85;

    /** 学習の区間の長さ [点]（≒ m）。 */
    private static final int SEGMENT = 25;
    private static final double GRAVITY = 9.81;

    private final CarSpec spec;
    private final CarCapability cap;
    private final Track track;
    private final double[] optimal;
    private final Personality personality;
    private final Random random;
    private final double halfWidth;

    private DrivingLine line;
    private double[] target;
    private double[] grip;
    private final double[] learned;
    private final boolean[] incident;
    private double lapBraking;
    /** スタートラインの上での揺らぎ（周をまたいで引き継ぐ）。 */
    private double startNoise = Double.NaN;
    private final Double fixedSpeed;

    private int index = -1;
    private double lateralError;
    private double steer;
    private double shift;
    /** ずらしの動く速さ [m/s]。 */
    private double shiftRate;
    private double followLimit = Double.POSITIVE_INFINITY;
    private double tractionGain = 1.0;
    private double followDecel;
    private double steerTrim;
    /** ブレーキの効きの見積もり。測ったとおりなら 1、下り坂や滑る路面で効かなければ下がる。 */
    private double brakeTrust = 1.0;
    private double lastSpeed;
    /** 目標速度を作ったときに見込んだ、路面の滑りやすさ（1 で普通）と、ブレーキの効き。 */
    private double roadGrip = 1.0;
    private double builtTrust = 1.0;
    /** 強く踏み続けているティック数。 */
    private int hardBraking;
    private int lastSegment = -1;
    private double travelled;
    private int laps;

    // ---- 駆け引き（コーナーごとに決める） ----
    /** いま向かっているコーナーの頂点（目標速度がいちばん低い点）。無ければ -1。 */
    private int cornerApex = -1;
    /** そのコーナーの出口（頂点の少し先）。ここを過ぎたらコーナーごとの決めごとを捨てる。 */
    private int cornerEnd = -1;
    /** このコーナーでミスをする（ブレーキが遅れて、はらむ）。 */
    private boolean cornerMistake;
    /** このコーナーのきつさ（0〜1）。 */
    private double cornerTight;
    /** このコーナーで、前の車のインに飛び込む。 */
    private boolean cornerAttack;
    /** このコーナーで、後ろの車に対してインを締める。 */
    private boolean cornerDefend;
    private boolean attackRolled;
    /** 飛び込んだ後、次に飛び込めるまでのコーナーの数。 */
    private int attackCooldown;
    private boolean defendRolled;
    /** 飛び込む側・締める側（+1 で右、-1 で左。コーナーのイン側）。 */
    private double insideSide;
    /** インを締めるときのずらし [m]。 */
    private double defendShift;
    /** このコーナーの目標速度に掛ける倍率（攻め・ミスで 1 より大きく、守りで小さく）。 */
    private double cornerBoost = 1.0;
    /** インに飛び込むとき、ブレーキを我慢するぶん（0.05 で 5% 遅く踏む）。 */
    private double lateBraking;
    /** 前を追いかけている・後ろから迫られている間の、全体の目標速度の倍率。 */
    private double push = 1.0;
    /** これまでのミス・飛び込み・ブロックの回数（調整用の記録）。 */
    private int mistakes;
    private double lastThrottle;
    private double lastBrake;
    private int attacks;
    private int defends;

    /** 外から決める速さの倍率（レースでの追い上げ・ゴール後のクールダウン）。 */
    private double paceScale = 1.0;

    /** 前の車との時間差 [s]（いなければ無限大）。 */
    private double gapAhead = Double.POSITIVE_INFINITY;
    /** 後ろの車との時間差 [s]（いなければ無限大）。 */
    private double gapBehind = Double.POSITIVE_INFINITY;

    // ---- 詰まったときの抜け出し ----
    /** 進もうとしているのに動けないティック数。 */
    private int blockedTicks;
    /** 止まりかけている間に出た、いちばん速い速度 [m/s]。 */
    private double stillPeak;
    /** 止まった車のすぐ後ろで待っているティック数。 */
    private int queuedTicks;
    /** 後ろへ下がる残りのティック。 */
    private int reverseTicks;
    /** 下がった後、詰まった所を外側へよけて通る残りのティック。 */
    private int detourTicks;
    private double detourShift;
    /** 下がるときのハンドル（-1〜1）。 */
    private double reverseSteer;
    /** すぐ後ろに車がいて、下がれない。 */
    private boolean carBehind;
    /** すぐ前で車が止まっている。 */
    private boolean stoppedAhead;

    /** 路面の滑りやすさ（雨なら 0.7 など）。 */
    private double surfaceGrip = 1.0;
    /** 速いほどグリップが落ちる路面なら、その濡れ具合（0〜1）。 */
    private double gripFades;

    public AiDriver(CarSpec spec, CarCapability cap, Track track, double[] optimalOffset, Personality personality) {
        this(spec, cap, track, optimalOffset, personality, null);
    }

    private AiDriver(CarSpec spec, CarCapability cap, Track track, double[] optimalOffset,
                     Personality personality, Double fixedSpeed) {
        this.spec = spec;
        this.cap = cap;
        this.track = track;
        this.optimal = optimalOffset;
        this.personality = personality;
        this.random = new Random(personality.seed());
        this.fixedSpeed = fixedSpeed;
        this.halfWidth = Math.max(spec.frontTrackWidth(), spec.rearTrackWidth()) * 0.5 + 0.35;
        int segments = (track.size() + SEGMENT - 1) / SEGMENT;
        this.learned = new double[segments];
        this.incident = new boolean[segments];
        java.util.Arrays.fill(learned, 1.0);
        newLap();
    }

    /** 性能測定用。決まった線を、決まった速度で走るだけの運転手。 */
    static AiDriver forTest(CarSpec spec, DrivingLine line, double speed) {
        Personality p = new Personality("test", 1.0, 1.0, 1.0, 0.0, 1.0, 1.0, 0.0, 1L);
        CarCapability dummy = new CarCapability(new double[]{5.0, 5.0}, new double[]{8.0, 8.0}, 9.0, 0.0, speed);
        return new AiDriver(spec, dummy, line.track, line.offset, p, speed);
    }

    /** 調整用：いまの状態を文字にする。 */
    public String debugState() {
        return String.format("thr=%.2f brk=%.2f steer=%.1f ", lastThrottle, lastBrake, Math.toDegrees(steer)) + String.format("shift=%.1f boost=%.3f late=%.2f push=%.3f atk=%s def=%s mis=%s apex=%d follow=%.1f gapA=%.2f gapB=%.2f",
                shift, cornerBoost, lateBraking, push, cornerAttack, cornerDefend, cornerMistake, cornerApex,
                followLimit > 1e6 ? -1.0 : followLimit * 3.6, gapAhead, gapBehind);
    }

    /** ミス・インへの飛び込み・ブロックの回数 {ミス, 飛び込み, ブロック}。 */
    public int[] raceStats() {
        return new int[]{mistakes, attacks, defends};
    }

    public Personality personality() {
        return personality;
    }

    public DrivingLine line() {
        return line;
    }

    public int index() {
        return index;
    }

    public int laps() {
        return laps;
    }

    /** ブレーキの効きの見積もり（1 で測ったとおり）。 */
    public double brakeTrust() {
        return brakeTrust;
    }

    /** 線からの横のずれ [m]（右が正）。追い抜きでずらしているぶんは引いた値。 */
    public double lateralError() {
        return lateralError;
    }

    /** いまの目標速度 [m/s]。 */
    public double targetSpeed() {
        if (index < 0) {
            return 0.0;
        }
        return Math.min(targetAt(index), followLimit);
    }

    /** 点 k の目標速度。追い上げ・守り・ミスのぶんと、ラインから外れているぶんを掛けたもの。 */
    private double targetAt(int k) {
        double scale = push * paceScale;
        double most = MAX_SCALE;
        if (cornerApex >= 0 && fixedSpeed == null && within(index, k, cornerEnd)) {
            scale *= cornerBoost;
            if (cornerMistake) {
                most += MISTAKE_OVER;
            }
        }
        if (fixedSpeed == null) {
            // 目標速度を上げると、横にもブレーキにも、その 2 乗ぶん余計にグリップが要る。追い上げ・飛び込み・ミスが
            // 重なっても、タイヤの限界は超えさせない（超えると、止まりきれずにまっすぐ壁へ向かう）
            scale = Math.min(scale, Math.max(1.0, most / Math.sqrt(personality.pace())));
        }
        double t = target[k] * scale;
        // 追い抜き・ブロックでラインからイン側へずれていると、そのぶん小回りになる。
        // 線から d ずれた平行な道の曲率は κ / (1 - κd)。回れる速さはその平方根に比例して落ちる
        if (Math.abs(shift) > 0.2) {
            double tight = 1.0 - line.curvature[k] * shiftAt(k);
            if (tight < 1.0) {
                t *= Math.sqrt(Math.max(0.3, tight));
            }
            // 外側でも、ラインから外れた入り方は少し苦しい（ラインへ戻る動きのぶん）
            if (Math.abs(line.curvature[k]) > 0.008) {
                t *= 1.0 - Math.min(0.03, 0.01 * Math.abs(shift));
            }
        }
        return t;
    }

    /**
     * 向かっているコーナーのブレーキが近いか、もうコーナーの中か。
     * 頂点まで減速しきるのに要る距離に、余裕を足して見る。
     */
    private boolean brakingSoon(int i, double v) {
        int n = line.size();
        if (cornerApex < 0) {
            return false;
        }
        // 頂点を過ぎて出口までの間は「最中」
        if (Math.floorMod(cornerApex - i, n) > n / 2) {
            return true;
        }
        double distance = 0.0;
        for (int k = i; k != cornerApex; k = (k + 1) % n) {
            distance += line.segment[k];
        }
        double vApex = target[cornerApex];
        double decel = Math.max(3.0, cap.brakeAt(Math.max(0.0, v)) * 0.8);
        double needed = v > vApex ? (v * v - vApex * vApex) / (2.0 * decel) : 0.0;
        return distance < needed + 15.0 + v * 0.8;
    }

    /** a から前へ数えて、k が end までの間にあるか。 */
    private boolean within(int a, int k, int end) {
        int n = line.size();
        return Math.floorMod(k - a, n) <= Math.floorMod(end - a, n);
    }

    /**
     * 目標速度に掛ける倍率を外から決める。1.0 で普段どおり。
     * レースで離れてしまった車の追い上げ（1 より少し大きく）や、ゴール後のクールダウン（小さく）に使う。
     */
    public void setPaceScale(double value) {
        paceScale = value;
    }

    /**
     * 路面全体のグリップの見込み。乾いた舗装が 1.0。
     *
     * @param value 低速でのグリップの倍率
     * @param fades 速いほどグリップが落ちる路面なら、その濡れ具合（0〜1）。落ちなければ 0
     */
    public void setSurfaceGrip(double value, double fades) {
        if (Math.abs(value - surfaceGrip) > 1.0e-3 || Math.abs(fades - gripFades) > 1.0e-3) {
            surfaceGrip = value;
            gripFades = fades;
            rebuildProfile();
        }
    }

    // ------------------------------------------------------------------
    // 周ごとの準備
    // ------------------------------------------------------------------

    /** 新しい周の線と目標速度を作る。個性と、その周のばらつきを入れる。 */
    private void newLap() {
        int n = track.size();
        double[] offset = new double[n];
        Personality p = personality;
        double wobble = fixedSpeed != null ? 0.0 : (1.0 - p.consistency()) * 2.0;
        // 50m ごとの乱数をなめらかにつないだ、その周だけの揺らぎ
        int knots = Math.max(4, n / 50);
        double[] noise = new double[knots];
        for (int k = 0; k < knots; k++) {
            noise[k] = random.nextGaussian() * wobble;
        }
        // スタートラインの上の揺らぎは周をまたいで同じにする（周が変わった瞬間に線が横へ跳ばないように）
        if (!Double.isNaN(startNoise)) {
            noise[0] = startNoise;
        }
        startNoise = noise[0];
        double[] spread = fixedSpeed != null ? new double[n] : apexSpread();
        for (int i = 0; i < n; i++) {
            double f = (double) i * knots / n;
            int k = (int) f;
            double t = f - k;
            t = t * t * (3 - 2 * t);
            double wiggle = noise[k % knots] * (1 - t) + noise[(k + 1) % knots] * t;
            double want = optimal[i] * p.lineFaith() + p.lineBias() + wiggle + spread[i];
            double lo = -track.widthLeft[i] + halfWidth + 0.2;
            double hi = track.widthRight[i] - halfWidth - 0.2;
            if (lo > hi) {
                want = (lo + hi) * 0.5;
            } else {
                want = Math.max(lo, Math.min(hi, want));
            }
            offset[i] = want;
        }
        // 揺らぎで線がカクつかないよう、軽くならす
        double[] smooth = new double[n];
        for (int i = 0; i < n; i++) {
            double s = 0;
            for (int k = -3; k <= 3; k++) {
                s += offset[((i + k) % n + n) % n];
            }
            smooth[i] = s / 7.0;
        }
        line = new DrivingLine(track, smooth);
        lapBraking = p.braking() * (1.0 + (fixedSpeed != null ? 0.0 : random.nextGaussian() * (1.0 - p.consistency()) * 0.08));
        lapBraking = Math.max(0.6, Math.min(0.98, lapBraking));
        rebuildProfile();
    }

    /**
     * きついコーナーで、内側の頂点をどれだけ離して回るか [m]（点ごと。外側へのずれ）。
     *
     * <p>全員が同じ最短の線を通ると、ヘアピンの内側の先端に車が集まって詰まる。道が広いコーナーほど、
     * 人ごと・コーナーごと・周ごとに頂点の位置を散らす。</p>
     */
    private double[] apexSpread() {
        int n = track.size();
        double[] out = new double[n];
        if (track.tight == null) {
            return out;
        }
        double share = 0.0;
        double last = 0.0;
        for (int i = 0; i < n; i++) {
            double tight = track.tight[i];
            if (tight != 0.0 && (last == 0.0 || Math.signum(tight) != Math.signum(last))) {
                // 新しいコーナー。最低でも少しは空ける
                share = 0.2 + 0.8 * random.nextDouble();
            }
            last = tight;
            double room = Math.min(MAX_APEX_ROOM, (track.widthLeft[i] + track.widthRight[i] - 9.0) * 0.25);
            if (room > 0.0) {
                out[i] = -tight * share * room;
            }
        }
        return out;
    }

    private void rebuildProfile() {
        int n = track.size();
        if (fixedSpeed != null) {
            target = new double[n];
            java.util.Arrays.fill(target, fixedSpeed);
            return;
        }
        // ブレーキの効きがはっきり悪ければ、路面そのものが滑ると見て、コーナーの速さも落とす
        roadGrip = Math.min(1.0, brakeTrust + 0.05);
        builtTrust = brakeTrust;
        grip = new double[n];
        for (int i = 0; i < n; i++) {
            grip[i] = learned[i / SEGMENT] * surfaceGrip * roadGrip;
        }
        target = SpeedProfile.compute(line, cap, grip, personality.pace(), lapBraking * brakeTrust / roadGrip,
                gripFades);
    }

    /** 周の終わり。はみ出しかけた区間は控えめに、きれいだった区間は少し攻める。 */
    private void finishLap() {
        laps++;
        double[] before = target;
        for (int s = 0; s < learned.length; s++) {
            if (incident[s]) {
                learned[s] = Math.max(0.72, learned[s] * 0.95);
            } else {
                learned[s] = Math.min(1.0, learned[s] + 0.01);
            }
            incident[s] = false;
        }
        newLap();
        // 周が変わった瞬間に目標速度が下がると、間に合わないブレーキになる（スタートラインの手前で減速して
        // 見えたり、次のコーナーへ速すぎる速度で入ったりする）。目の前の区間は前の周の目標を下回らせない
        if (before != null && fixedSpeed == null && index >= 0) {
            int n = track.size();
            double d = 0.0;
            for (int k = index; d < CARRY_OVER; k = (k + 1) % n) {
                target[k] = Math.max(target[k], before[k]);
                d += line.segment[k];
            }
        }
    }

    // ------------------------------------------------------------------
    // 運転
    // ------------------------------------------------------------------

    /**
     * 1 ティック分の操作を決める。
     *
     * @param state  車の状態（Kuruma の物理の状態そのもの）
     * @param x      車の位置
     * @param z      車の位置
     * @param others まわりの車
     */
    public CarInput drive(CarState state, double x, double z, List<Opponent> others) {
        locate(x, z);
        int n = line.size();
        int i = index;
        double v = state.forwardSpeed;
        double speed = Math.hypot(state.forwardSpeed, state.lateralSpeed);

        // ---- 線の上での位置 ----
        double hx = -Math.sin(line.heading[i]);
        double hz = Math.cos(line.heading[i]);
        double rx = -hz;
        double rz = hx;
        double ex = x - line.x[i];
        double ez = z - line.z[i];
        double e = ex * rx + ez * rz;
        double along = ex * hx + ez * hz;
        lateralError = e - shift;

        // ---- 進み具合（周回の数え） ----
        int segment = i / SEGMENT;
        if (lastSegment >= 0 && segment != lastSegment) {
            int diff = segment - lastSegment;
            int segs = learned.length;
            if (diff < -segs / 2) {
                diff += segs;
            } else if (diff > segs / 2) {
                diff -= segs;
            }
            if (diff > 0) {
                travelled += diff;
            }
            if (lastSegment > segment && diff > 0 && travelled > segs * 0.6 && fixedSpeed == null) {
                travelled = 0;
                finishLap();
            }
        }
        lastSegment = segment;

        // ---- コーナーとまわりの車 ----
        updateCorner(i, v);
        updateTraffic(x, z, v, others);

        // ---- ハンドル ----
        double lookahead = clamp(3.5 + 0.28 * speed, 5.0, 45.0);
        int j = ahead(i, lookahead + along);
        double sj = shiftAt(j);
        double tx = line.x[j] + (-Math.cos(line.heading[j])) * sj;
        double tz = line.z[j] + (-Math.sin(line.heading[j])) * sj;
        double dx = tx - x;
        double dz = tz - z;
        double toTarget = Math.atan2(-dx, dz);
        double course = speed > 2.0 ? Math.atan2(-state.velocityX(), state.velocityZ()) : state.yaw;
        double alpha = DrivingLine.wrap(toTarget - course);
        double dist = Math.max(1.0, Math.hypot(dx, dz));
        double curvature = 2.0 * Math.sin(alpha) / dist;
        double wheelBase = spec.wheelBase();
        // 進んでいる向き（横滑りの角）を基準に、曲がりたい曲率のぶん切る
        double beta = speed > 2.0 ? Math.atan2(state.lateralSpeed, Math.abs(state.forwardSpeed)) : 0.0;
        double desired = beta + Math.atan(wheelBase * curvature);
        // アンダーステアのぶん、曲がりきれていなければ足す（ヨーの速さで見る）
        double yawWanted = speed * curvature;
        desired += 0.10 * (yawWanted - state.yawRate);
        // 外へふくらみ続けるぶん（タイヤのたわみ）は、ずれを積み上げて少しずつ足す
        if (speed > 5.0 && Math.abs(lateralError) < 3.0) {
            steerTrim = clamp(steerTrim - 0.0035 * lateralError, -0.05, 0.05);
        } else {
            steerTrim *= 0.9;
        }
        // 速いほど早く忘れる。積み上げたままだと、高速の直線で車が左右に揺れ始め、揺れたままブレーキに入って滑る
        steerTrim *= 1.0 - Math.min(0.5, TRIM_FADE * speed * speed);
        desired += steerTrim;
        // 前輪が滑りすぎる角度までは切らない（前軸の進む向き ± 限界）
        double a = spec.wheelForwardOffset(Wheel.FRONT_LEFT);
        double frontCourse = Math.abs(state.forwardSpeed) > 1.0
                ? Math.atan2(state.lateralSpeed + a * state.yawRate, Math.abs(state.forwardSpeed)) : 0.0;
        double slipLimit = 0.13;
        desired = clamp(desired, frontCourse - slipLimit, frontCourse + slipLimit);
        double max = spec.maxSteerAngle();
        desired = clamp(desired, -max, max);
        double rate = 2.6 / personality.smoothness() * FlatSim.TICK;
        steer += clamp(desired - steer, -rate, rate);

        // ---- アクセルとブレーキ ----
        double vHere = Math.min(targetAt(i), followLimit);
        double need = 0.0;
        double horizon = v * v / (2.0 * 3.0) + 15.0;
        double d = -along;
        int k = i;
        for (int step = 0; step < n && d < horizon; step++) {
            d += line.segment[k];
            k = (k + 1) % n;
            double vt = targetAt(k);
            if (v > vt && d > 0.5) {
                need = Math.max(need, (v * v - vt * vt) / (2.0 * d));
            }
        }
        if (followLimit < v) {
            need = Math.max(need, (v - followLimit) * 1.5);
        }
        need = Math.max(need, followDecel);
        // 踏んでいるのに思ったほど減速していなければ（下り坂・段差・滑る路面）、効きの見積もりを下げて、
        // 次からは早めに踏む
        double braked = lastSpeed - speed;
        lastSpeed = speed;
        if (lastBrake > 0.9 && speed > 12.0 && fixedSpeed == null
                && Math.abs(speed * state.yawRate) < 1.5 && Math.abs(state.slipAngle()) < 0.03) {
            hardBraking++;
            if (hardBraking > 5) {
                double got = (braked / FlatSim.TICK - GRAVITY * line.slope[i]) / (cap.brakeAt(v) * grip0(i, v) / roadGrip);
                if (got > 0.2 && got < 1.5) {
                    brakeTrust += clamp(clamp(got, 0.5, 1.0) - brakeTrust, -0.02, 0.004);
                }
            }
        } else {
            hardBraking = 0;
        }
        if (fixedSpeed == null && builtTrust - brakeTrust > 0.03 && lastBrake <= 0.0 && !brakingSoon(i, v)) {
            // 滑ると分かったら、次の周を待たずに、次のコーナーから早めに踏む
            rebuildProfile();
        }
        double brakeMax = cap.brakeAt(Math.max(0.0, v)) * grip0(i, v) * brakeTrust / roadGrip;
        double needFraction = brakeMax > 0.0 ? need / brakeMax : 0.0;
        double throttle;
        double brake;
        double vLook = Math.min(vHere, targetAt(ahead(i, Math.max(2.0, v * 0.15))));
        boolean sliding = Math.abs(state.slipAngle()) > 0.08;
        double brakeAt = lapBraking * BRAKE_START * (cornerAttack && !sliding ? 1.0 + lateBraking : 1.0);
        if (needFraction > brakeAt || v > vLook + 1.5) {
            brake = clamp(needFraction * 1.08 + 0.12 * (v - vLook), 0.0, 1.0);
            throttle = 0.0;
        } else if (v < vLook - 0.3) {
            brake = 0.0;
            throttle = clamp(0.55 + 0.6 * (vLook - v), 0.0, 1.0);
        } else {
            brake = 0.0;
            throttle = clamp(0.35 + 0.8 * (vLook - v), 0.0, 1.0);
        }
        // 後輪が滑りだしたら・駆動輪が空転したらアクセルを戻す（AI 自身のトラクションコントロール）
        double b = -spec.wheelForwardOffset(Wheel.REAR_LEFT);
        double tractionCut = 1.0;
        if (Math.abs(state.forwardSpeed) > 3.0) {
            double rearSlip = Math.abs(Math.atan2(state.lateralSpeed - b * state.yawRate, Math.abs(state.forwardSpeed)));
            if (rearSlip > 0.05) {
                // アクセルを全部は戻さない。戻しきると荷重が前へ抜けて、かえって後ろが出る（タックイン）
                tractionCut = Math.min(tractionCut, clamp(1.0 - (rearSlip - 0.05) / 0.08, 0.35, 1.0));
            }
        }
        double spin = 0.0;
        double lock = 0.0;
        for (Wheel w : Wheel.VALUES) {
            double ratio = state.wheelSlipRatio[w.ordinal()];
            if (spec.driveShare(w) > 0.0) {
                spin = Math.max(spin, ratio);
            }
            lock = Math.min(lock, ratio);
        }
        if (spin > 0.08) {
            tractionCut = Math.min(tractionCut, clamp(1.0 - (spin - 0.08) / 0.12, 0.0, 1.0));
        }
        // コーナーの外へふくらんでいたらアクセルを控える（立ち上がりで踏みすぎない）
        double bend = line.curvature[ahead(i, 6.0)];
        double wide = Math.abs(bend) > 0.004 ? -lateralError * Math.signum(bend) : 0.0;
        if (wide > 0.7) {
            // 止まりかけのときまで絞ると、壁際から動き出せない
            tractionCut = Math.min(tractionCut, clamp(1.0 - (wide - 0.7) / 1.0, speed < 6.0 ? 0.7 : 0.2, 1.0));
        }
        // 急に全開へ戻さない（滑りが収まった瞬間にまた空転するため）
        tractionGain = Math.min(tractionCut, tractionGain + 0.12);
        throttle *= tractionGain;
        // 車輪がロックしかけたらブレーキを緩める（AI 自身の ABS）
        if (lock < -0.12) {
            brake *= clamp(1.0 - (-lock - 0.12) / 0.2, 0.35, 1.0);
        }

        // ---- 学習のための記録 ----
        double fromCenter = line.offset[i] + e;
        double room = fromCenter >= 0 ? track.widthRight[i] - fromCenter : track.widthLeft[i] + fromCenter;
        // 攻めたコーナー・ミスしたコーナーでのはみ出しは、わざとなので学習に数えない
        boolean onPurpose = cornerApex >= 0 && (cornerAttack || cornerMistake);
        if (!onPurpose && (room < halfWidth - 0.2 || Math.abs(state.slipAngle()) > 0.2 || wide > 1.6)) {
            int seg = Math.max(0, i - 15) / SEGMENT;
            incident[seg] = true;
            incident[i / SEGMENT] = true;
        }

        double axis = clamp(steer / max, -1.0, 1.0);
        lastThrottle = throttle;
        lastBrake = brake;
        if (fixedSpeed == null && unblock(state, speed, DrivingLine.wrap(toTarget - state.yaw))) {
            return reverse(spec, state, reverseSteer);
        }
        return pedals(spec, state, throttle, brake, axis);
    }

    /** 点 i を速さ v で走るときのグリップの倍率。 */
    private double grip0(int i, double v) {
        return (grip == null ? 1.0 : grip[i]) * SpeedProfile.fade(gripFades, v);
    }

    /** 動けないまま、これだけ経ったら下がる [ティック]。 */
    private static final int BLOCKED_LIMIT = 16;
    /** 止まった車の後ろで、これだけ待ったら場所を空けるために下がる [ティック]。 */
    private static final int QUEUED_LIMIT = 30;

    /**
     * 壁や車に引っかかって動けなくなっていたら、少し下がってから、外側をよけて通り直す。
     * 止まった車のすぐ後ろで待っているときも、前の車が下がれるように場所を空ける。
     *
     * @param error 狙う点が、いまの向きからどれだけずれているか [rad]（右が正）
     * @return 下がっている最中か
     */
    private boolean unblock(CarState state, double speed, double error) {
        if (detourTicks > 0) {
            detourTicks--;
        }
        if (reverseTicks > 0) {
            reverseTicks--;
            if (reverseTicks == 0 || carBehind) {
                reverseTicks = 0;
                steer = 0.0;
                shiftRate = 0.0;
                return false;
            }
            return true;
        }
        boolean still = speed < 1.0;
        if (!still) {
            stillPeak = 0.0;
        }
        // 出足の遅い車の発進や上り坂を「動けない」と間違えないよう、少しずつでも速くなっている間は数えない
        boolean gaining = still && speed > stillPeak + 0.04;
        if (gaining) {
            stillPeak = speed;
        }
        blockedTicks = still && !gaining && lastThrottle > 0.05 && !stoppedAhead ? blockedTicks + 1 : Math.max(0, blockedTicks - 2);
        queuedTicks = still && stoppedAhead ? queuedTicks + 1 : 0;
        boolean blocked = blockedTicks > BLOCKED_LIMIT;
        if (!blocked && queuedTicks <= QUEUED_LIMIT || carBehind) {
            return false;
        }
        blockedTicks = 0;
        stillPeak = 0.0;
        queuedTicks = 0;
        double inside = track.tight != null && track.tight[index] != 0.0 ? Math.signum(track.tight[index])
                : Math.signum(line.curvature[index]);
        if (Math.abs(error) > 0.35) {
            // 狙う点のほうへ鼻先が向くように下がる（下がるときは、ハンドルと逆へ鼻先が振れる）
            reverseSteer = -Math.signum(error);
        } else {
            // 向きは合っているのに進めない。内側の角に引っかかっているので、鼻先を外側へ振る
            reverseSteer = inside;
        }
        reverseTicks = blocked ? 24 + random.nextInt(10) : 14 + random.nextInt(10);
        if (spec.isManual()) {
            // バックへ入れるのに、2 回の変速ぶん余計にかかる
            reverseTicks += 14;
        }
        if (blocked) {
            detourTicks = 90;
            double room = inside > 0.0 ? line.roomLeft(index) : line.roomRight(index);
            detourShift = -inside * clamp(room - halfWidth - 0.5, 0.0, 3.0);
        }
        return true;
    }

    /** 後ろへ下がる操作。オートマは、止まっているときにブレーキを踏むとバックに入る。 */
    private static CarInput reverse(CarSpec spec, CarState state, double steerAxis) {
        boolean down = spec.isManual() && state.shiftTimer <= 0.0 && state.gear > -1;
        if (spec.isManual()) {
            return CarInput.analog(state.gear < 0 ? 0.7 : 0.0, 0.0, steerAxis, false, down, 0.0).withDirectSteer(true);
        }
        return CarInput.analog(0.0, 0.7, steerAxis, false, false, 0.0).withDirectSteer(true);
    }

    /**
     * ペダルとハンドルから入力を作る。マニュアルの車なら変速も自分で行う
     * （回転で上げ下げするだけの簡単なもの）。
     */
    static CarInput pedals(CarSpec spec, CarState state, double throttle, double brake, double steerAxis) {
        // Kuruma のオートマは、止まっているときにブレーキを踏むとバックに入る（ブレーキがバックのアクセルになる）。
        // 止まりかけ・止まっているときは、ブレーキの代わりにサイドブレーキで止めておく
        double handbrake = 0.0;
        if (brake > 0.0 && state.forwardSpeed < STOPPED_SPEED) {
            handbrake = 1.0;
            brake = 0.0;
            throttle = 0.0;
        }
        boolean up = false;
        boolean down = false;
        if (spec.isManual() && state.shiftTimer <= 0.0) {
            if (state.gear < 1 && brake < 0.5) {
                up = true;
            } else if (state.engineRpm > spec.upshiftRpm() && state.gear < spec.forwardGears() && throttle > 0.2) {
                up = true;
            } else if (state.engineRpm < spec.downshiftRpm() && state.gear > 1) {
                down = true;
            }
        }
        return CarInput.analog(throttle, brake, steerAxis, up, down, handbrake).withDirectSteer(true);
    }

    /** その場で止まって待つ操作（スタート前など）。サイドブレーキを引き、ブレーキは踏まない。 */
    public static CarInput hold() {
        return CarInput.analog(0.0, 0.0, 0.0, false, false, 1.0).withDirectSteer(true);
    }

    /** 一番近い線の点を探す。前回の近くから探し、遠ければ全体から。 */
    private void locate(double x, double z) {
        int n = line.size();
        if (index < 0) {
            index = nearest(x, z, 0, n);
            return;
        }
        int best = index;
        double bestD = dist2(best, x, z);
        for (int k = -10; k <= 60; k++) {
            int i = ((index + k) % n + n) % n;
            double d = dist2(i, x, z);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (bestD > 30.0 * 30.0) {
            best = nearest(x, z, 0, n);
        }
        index = best;
    }

    /** 車を置き直したときに呼ぶ（いまの位置から探し直す）。 */
    public void relocate() {
        index = -1;
        lastSegment = -1;
        shift = 0.0;
        shiftRate = 0.0;
        blockedTicks = 0;
        queuedTicks = 0;
        reverseTicks = 0;
        detourTicks = 0;
    }

    private int nearest(double x, double z, int from, int count) {
        int best = from;
        double bestD = Double.MAX_VALUE;
        for (int k = 0; k < count; k++) {
            int i = (from + k) % line.size();
            double d = dist2(i, x, z);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private double dist2(int i, double x, double z) {
        double dx = line.x[i] - x;
        double dz = line.z[i] - z;
        return dx * dx + dz * dz;
    }

    /** i から距離 distance だけ先の点。 */
    private int ahead(int i, double distance) {
        int n = line.size();
        double d = 0.0;
        int k = i;
        for (int step = 0; step < n && d < distance; step++) {
            d += line.segment[k];
            k = (k + 1) % n;
        }
        return k;
    }

    /** 点 j での、追い抜きのためのずらし [m]。遠い先ほど今のずらしをそのまま使う。 */
    private double shiftAt(int j) {
        double lo = -line.roomLeft(j) + halfWidth + SHIFT_MARGIN;
        double hi = line.roomRight(j) - halfWidth - SHIFT_MARGIN;
        if (lo > hi) {
            return 0.0;
        }
        return clamp(shift, lo, hi);
    }

    // ------------------------------------------------------------------
    // まわりの車
    // ------------------------------------------------------------------

    /**
     * 向かっているコーナーを見つけ、コーナーごとの決めごと（ミスをするか）をする。
     *
     * <p>コーナーは「この先で目標速度がいちばん低くなる点」。いまの速度より十分低ければ
     * ブレーキの要るコーナーとみなす。頂点の少し先を過ぎるまでは同じコーナーとして扱う。</p>
     */
    private void updateCorner(int i, double v) {
        if (fixedSpeed != null) {
            return;
        }
        int n = line.size();
        if (cornerApex >= 0 && Math.floorMod(cornerEnd - i, n) < n / 2) {
            return;
        }
        // 前のコーナーは終わった。次を探す
        cornerApex = -1;
        cornerMistake = false;
        cornerTight = 0.0;
        cornerAttack = false;
        cornerDefend = false;
        attackRolled = false;
        defendRolled = false;
        cornerBoost = 1.0;
        lateBraking = 0.0;
        double horizon = Math.max(80.0, v * v / (2.0 * 4.0) + 40.0);
        double d = 0.0;
        int k = i;
        int best = -1;
        double bestV = Double.MAX_VALUE;
        for (int step = 0; step < n && d < horizon; step++) {
            d += line.segment[k];
            k = (k + 1) % n;
            if (target[k] < bestV) {
                bestV = target[k];
                best = k;
            }
        }
        if (best < 0 || bestV > Math.max(v, target[i]) * 0.9) {
            return;
        }
        cornerApex = best;
        cornerEnd = (best + 25) % n;
        if (attackCooldown > 0) {
            attackCooldown--;
        }
        insideSide = Math.signum(line.curvature[best]);
        // ヘアピンのようなきついコーナーか（前後 20m で見る）
        cornerTight = 0.0;
        if (track.tight != null) {
            for (int t = -20; t <= 20; t += 2) {
                cornerTight = Math.max(cornerTight, Math.abs(track.tight[Math.floorMod(best + t, n)]));
            }
        }
        if (cornerTight > 0.4) {
            // イン側は 1 台ぶんの場所しか無いことが多い。飛び込みもブロックもせず、列のまま回る
            attackRolled = true;
            defendRolled = true;
        }
        // たまにミスをする。追いかけている・迫られているときは増える
        double chance = 0.006 + (1.0 - personality.consistency()) * 0.10;
        if (gapAhead < 1.2) {
            chance += 0.02;
        }
        if (gapBehind < 0.8) {
            chance += 0.012;
        }
        if (random.nextDouble() < chance) {
            cornerMistake = true;
            cornerBoost = 1.05;
            mistakes++;
        }
    }

    private void updateTraffic(double x, double z, double v, List<Opponent> others) {
        int n = line.size();
        int i = index;
        double limit = Double.POSITIVE_INFINITY;
        double decel = 0.0;
        double myLen = Math.max(3.5, spec.wheelBase() + 1.4);
        double hx0 = -Math.sin(line.heading[i]);
        double hz0 = Math.cos(line.heading[i]);
        double e0 = (x - line.x[i]) * (-hz0) + (z - line.z[i]) * hx0;
        double width = halfWidth * 2.0;
        double eager = personality.aggression();
        // ブレーキの要るコーナーの手前か最中か（このときは追い抜きのために横へ動き出さない）
        boolean cornerBusy = cornerApex >= 0 && brakingSoon(i, v);
        double avoid = Double.NaN;
        double pass = Double.NaN;
        double nearestAhead = Double.POSITIVE_INFINITY;
        double nearestBehind = Double.POSITIVE_INFINITY;
        // この先で道が 2 台ぶんより狭くなるか（狭い所へ並んだまま入らない）
        boolean narrows = narrowest(i, 20.0 + v * 1.8) < width * 2.0 + 1.0;
        boolean alongside = false;
        carBehind = false;
        stoppedAhead = false;
        for (Opponent o : others) {
            double ox = o.x() - x;
            double oz = o.z() - z;
            if (Math.hypot(ox, oz) > 90.0) {
                continue;
            }
            // 相手を線に投影する（自分の近くから探す）
            int best = i;
            double bestD = Double.MAX_VALUE;
            for (int k = -45; k <= 90; k++) {
                int idx = ((i + k) % n + n) % n;
                double dx = line.x[idx] - o.x();
                double dz = line.z[idx] - o.z();
                double dd = dx * dx + dz * dz;
                if (dd < bestD) {
                    bestD = dd;
                    best = idx;
                }
            }
            if (bestD > 12.0 * 12.0) {
                continue;
            }
            int gap = best - i;
            if (gap < -n / 2) {
                gap += n;
            } else if (gap > n / 2) {
                gap -= n;
            }
            double ahead = gap;
            double hx = -Math.sin(line.heading[best]);
            double hz = Math.cos(line.heading[best]);
            double oe = (o.x() - line.x[best]) * (-hz) + (o.z() - line.z[best]) * hx;
            double ov = o.vx() * hx + o.vz() * hz;
            double clearance = Math.abs(ahead) - (myLen + o.length()) * 0.5;
            double speedRef = Math.max(5.0, v);

            if (ahead < 0.0 && clearance < 1.5 && Math.abs(oe - e0) < width + 0.3) {
                carBehind = true;
            }
            if (ahead > myLen * 0.9 && ahead < 70.0) {
                // ---- 前の車 ----
                nearestAhead = Math.min(nearestAhead, Math.max(0.0, clearance) / speedRef);
                boolean behindIt = Math.abs(oe - e0) < width + 0.3;
                boolean inPath = Math.abs(oe - shift) < width + 0.5;
                boolean closing = v > ov - 0.5;
                double leftEdge = -line.roomLeft(best) + halfWidth + 0.2;
                double rightEdge = line.roomRight(best) - halfWidth - 0.2;

                // コーナーの手前でぴったり追いついていれば、インに飛び込むかを 1 回だけ決める。
                // 飛び込んだ後の 2 コーナーは飛び込まない（毎コーナー仕掛けると、レースが荒れるだけになる）
                if (cornerApex >= 0 && !attackRolled && attackCooldown <= 0
                        && !narrows && clearance / speedRef < 0.5 && v > ov - 0.3 && within(i, best, cornerApex)) {
                    attackRolled = true;
                    if (random.nextDouble() < 0.15 + 0.4 * eager) {
                        double inside = oe + insideSide * (width + 0.9);
                        if (inside >= leftEdge - 0.4 && inside <= rightEdge + 0.4) {
                            cornerAttack = true;
                            attacks++;
                            attackCooldown = 3;
                            // ブレーキを我慢して奥まで突っ込む（頂点の速さは上げない。インは小回りなので、そこは守る）
                            lateBraking = 0.03 + 0.04 * eager;
                        }
                    }
                }
                // 止まっている車は、コーナーの中でも、広いほうへよけて通る（後ろで待っていると、列ごと詰まる）
                boolean stopped = ov < 2.5 && clearance < 5.0 + v * 1.5;
                if (stopped && Math.abs(oe - e0) < width + 0.3 && clearance < 3.0 && Math.abs(v) < 1.0) {
                    stoppedAhead = true;
                }
                if (stopped && Math.abs(oe - e0) < width + 1.2) {
                    double left = oe - width - 1.0;
                    double right = oe + width + 1.0;
                    double pick = rightEdge - right > left - leftEdge ? right : left;
                    pass = clamp(pick, leftEdge, rightEdge);
                } else if (cornerAttack && within(i, best, cornerEnd)) {
                    pass = clamp(oe + insideSide * (width + 0.9), leftEdge, rightEdge);
                } else if (inPath && closing && !cornerBusy && !narrows) {
                    // 直線で速さに差があれば、空いている側から抜く（コーナーの手前・最中は横へ動かない）
                    double passLeft = oe - width - 1.0;
                    double passRight = oe + width + 1.0;
                    boolean canLeft = passLeft >= leftEdge;
                    boolean canRight = passRight <= rightEdge;
                    if ((canLeft || canRight) && clearance < 25.0 + 20.0 * eager) {
                        double pick;
                        if (canLeft && canRight) {
                            pick = Math.abs(passLeft - shift) < Math.abs(passRight - shift) ? passLeft : passRight;
                        } else {
                            pick = canLeft ? passLeft : passRight;
                        }
                        pick = clamp(pick, -MAX_PASS_SHIFT, MAX_PASS_SHIFT);
                        if (Double.isNaN(pass) || Math.abs(pick) > Math.abs(pass)) {
                            pass = pick;
                        }
                    }
                }
                // まだ真後ろにいる間は、追突しない速さに抑える
                if (behindIt && closing) {
                    double safeGap = 1.5 + v * (0.30 - 0.12 * eager);
                    double allowed = ov + 0.8 * (clearance - safeGap);
                    if (stopped && clearance > 1.5) {
                        // よけるには、ゆっくりでも動いていないといけない
                        allowed = Math.max(allowed, 2.5);
                    }
                    limit = Math.min(limit, Math.max(0.0, allowed));
                    // 相手もこの先のコーナーで減速するはず。自分の目標速度で見積もる
                    double ovSoon = Math.min(ov, target[ahead(best, Math.max(5.0, ov * 0.8))]);
                    if (v > ovSoon) {
                        double room2 = Math.max(0.5, clearance - 2.0);
                        decel = Math.max(decel, (v - ovSoon) * (v - ovSoon) / (2.0 * room2));
                    }
                }
            } else if (ahead > -myLen * 1.2 && ahead <= myLen * 0.9) {
                // ---- 横に並んでいる。ぶつからない間隔を空ける ----
                double sep = oe - e0;
                if (Math.abs(sep) < width + 1.2) {
                    alongside = true;
                }
                if (narrows && ahead > 0.0 && Math.abs(sep) >= width * 0.6) {
                    // この先は並んで走れない。少しでも前にいる相手を先に行かせる
                    limit = Math.min(limit, Math.max(3.0, ov - 1.5));
                }
                if (Math.abs(sep) < width + 1.0) {
                    double away = sep > 0 ? oe - width - 1.0 : oe + width + 1.0;
                    double leftEdge = -line.roomLeft(i) + halfWidth + 0.1;
                    double rightEdge = line.roomRight(i) - halfWidth - 0.1;
                    if (away < leftEdge || away > rightEdge) {
                        // 逃げる余地が無い。相手が少しでも前なら、引いて後ろにつく
                        if (ahead > 0.0) {
                            limit = Math.min(limit, Math.max(0.0, ov - 1.5));
                        }
                        away = clamp(away, leftEdge, rightEdge);
                    }
                    if (Double.isNaN(avoid) || Math.abs(away - e0) > Math.abs(avoid - e0)) {
                        avoid = away;
                    }
                }
            } else if (ahead <= -myLen * 1.2 && ahead > -40.0) {
                // ---- 後ろの車 ----
                double closingBehind = ov - v;
                double timeGap = Math.max(0.0, clearance) / speedRef;
                nearestBehind = Math.min(nearestBehind, timeGap);
                // 迫られていれば、コーナーの手前で 1 回だけインを締めるかを決める（動くのは 1 回だけ）
                if (cornerApex >= 0 && !defendRolled && !alongside && (timeGap < 0.4 || (timeGap < 0.8 && closingBehind > 1.5))) {
                    defendRolled = true;
                    if (random.nextDouble() < 0.08 + 0.2 * eager) {
                        double room = insideSide > 0 ? line.roomRight(i) : line.roomLeft(i);
                        double amount = Math.min(2.0, room - halfWidth - 0.3);
                        if (amount > 0.5) {
                            cornerDefend = true;
                            defends++;
                            defendShift = insideSide * amount;
                            // 締めたぶん、コーナーへの入り方は少しきつくなる
                            cornerBoost = Math.min(cornerBoost, 0.985);
                        }
                    }
                }
            }
        }
        gapAhead = nearestAhead;
        gapBehind = nearestBehind;
        followLimit = limit;
        followDecel = decel;
        // 追いかけている間・迫られている間は、少しだけ攻める
        double wantPush = 1.0;
        if (gapAhead < 1.5) {
            wantPush += 0.004 + 0.006 * eager;
        } else if (gapBehind < 0.8) {
            wantPush += 0.003;
        }
        push += clamp(wantPush - push, -0.001, 0.001);

        double wantShift;
        if (!Double.isNaN(avoid)) {
            wantShift = avoid;
        } else if (!Double.isNaN(pass)) {
            wantShift = pass;
        } else if (detourTicks > 0) {
            wantShift = detourShift;
        } else if (cornerDefend && cornerApex >= 0) {
            wantShift = defendShift;
        } else if (cornerBusy) {
            // コーナーの手前・最中は、いまのずらしのまま（急に線へ戻ると、そのぶんきつく曲がることになる）。
            // ただし大きくずれていれば、少しずつ線へ寄せる
            wantShift = clamp(shift, -MAX_HELD_SHIFT, MAX_HELD_SHIFT);
            if (cornerTight > 0.4 && wantShift * insideSide > MAX_TIGHT_INSIDE) {
                // きついコーナーでは、イン側にずれたまま入らない（小回りになって、内側に詰まる）
                wantShift = insideSide * MAX_TIGHT_INSIDE;
            }
        } else {
            wantShift = 0.0;
        }
        if (Double.isNaN(avoid) && fixedSpeed == null && v > 8.0) {
            wantShift = fitAhead(i, v, wantShift);
        }
        // ずらしは、なめらかに動かす。横へ動く速さ（1 秒で 1.6m、並んだ車をよけるときは 2.5m）だけでなく、
        // 動き出し・止まり方もゆっくりにする。急に横へ動き出すと、高速では車が左右に振られて収まらなくなる
        double maxRate = Double.isNaN(avoid) ? 1.6 : 2.5;
        double wantRate = clamp((wantShift - shift) * 1.5, -maxRate, maxRate);
        double accel = (Double.isNaN(avoid) ? 2.0 : 3.0) * FlatSim.TICK;
        shiftRate += clamp(wantRate - shiftRate, -accel, accel);
        shift += shiftRate * FlatSim.TICK;
    }

    /**
     * この先で道が狭くなるなら、そこへ着くまでにゆっくり戻れるところまで、ずらしを抑える。
     *
     * <p>直線で大きくずれて抜きにかかったまま狭いコーナーへ入ると、ブレーキの最中に急に横へ寄ることになり、
     * 止まりきれずに外へ出る。</p>
     */
    private double fitAhead(int i, double v, double want) {
        int n = line.size();
        double lo = Double.NEGATIVE_INFINITY;
        double hi = Double.POSITIVE_INFINITY;
        double d = 0.0;
        for (int k = i, step = 0; step < n && d < v * RETURN_TIME; step += 2, k = (k + 2) % n) {
            double drift = RETURN_RATE * d / v;
            lo = Math.max(lo, -line.roomLeft(k) + halfWidth + SHIFT_MARGIN - drift);
            hi = Math.min(hi, line.roomRight(k) - halfWidth - SHIFT_MARGIN + drift);
            d += 2.0 * line.segment[k];
        }
        if (lo > hi) {
            return clamp((lo + hi) * 0.5, -1.0, 1.0);
        }
        return clamp(want, lo, hi);
    }

    /** 点 i から distance 先までで、いちばん狭い道幅 [m]。 */
    private double narrowest(int i, double distance) {
        int n = line.size();
        double least = Double.MAX_VALUE;
        double d = 0.0;
        for (int k = i, step = 0; step < n && d < distance; step += 4, k = (k + 4) % n) {
            least = Math.min(least, track.widthLeft[k] + track.widthRight[k]);
            d += 4.0 * line.segment[k];
        }
        return least;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
