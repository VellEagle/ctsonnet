package com.velleagle.ctsonnet.ai;

/**
 * 線の各点での目標速度を決める。
 *
 * <ol>
 *   <li>曲がり具合と横グリップから、その点で出せる最高速を決める</li>
 *   <li>前から順に「加速して届く速度」で抑える</li>
 *   <li>後ろから順に「ブレーキで間に合う速度」で抑える（ここでブレーキポイントが決まる）</li>
 * </ol>
 * <p>加速・減速と横グリップは摩擦円で分け合う（曲がりながら全開・全制動はできない）。</p>
 */
public final class SpeedProfile {

    private static final double GRAVITY = 9.81;
    /**
     * 曲がりながらのブレーキで、横に使うグリップを何倍に見積もるか。
     *
     * <p>奥ほどきつくなるコーナーでは、少しでも速いと、横にグリップを取られてブレーキが効かなくなり、
     * もっと速いまま奥へ入ってしまう。そうならないよう、曲がり始める前に多めに落としておく。</p>
     */
    private static final double TRAIL_MARGIN = 1.2;

    /** 濡れた路面で、これより遅ければグリップが落ちない速さ [m/s]（30 km/h）。 */
    private static final double WET_FADE_FROM = 30.0 / 3.6;
    /** そこから 1 m/s 速くなるごとに落ちる割合。 */
    private static final double WET_FADE_PER_SPEED = 0.0073;
    /** 落ちても、低速のときの何割までか。 */
    private static final double WET_FADE_MIN = 0.70;

    private SpeedProfile() {
    }

    /**
     * 濡れた舗装のグリップが、低速のときの何割になるか。速いほど、タイヤが水の膜に乗って滑る。
     * Kuruma 2.4.0 からの仕組みに合わせてある（30 km/h で 0.78、80 km/h で 0.70、175 km/h 以上で 0.55）。
     */
    private static double wetFade(double speed) {
        return Math.max(WET_FADE_MIN, Math.min(1.0, 1.0 - WET_FADE_PER_SPEED * (speed - WET_FADE_FROM)));
    }

    /** {@link #wetFade} を、濡れ具合（0〜1）のぶんだけ効かせたもの。 */
    static double fade(double wetness, double speed) {
        return wetness <= 0.0 ? 1.0 : 1.0 - (1.0 - wetFade(speed)) * wetness;
    }

    /**
     * @param grip       グリップの倍率（点ごと）。null なら全点 1.0
     * @param pace       横グリップをどこまで使うか
     * @param braking    減速をどこまで使うか
     */
    public static double[] compute(DrivingLine line, CarCapability cap, double[] grip, double pace, double braking) {
        return compute(line, cap, grip, pace, braking, 0.0);
    }

    /**
     * @param fades 速いほどグリップが落ちる路面なら、その濡れ具合（0〜1。{@link #wetFade}）。落ちなければ 0
     */
    public static double[] compute(DrivingLine line, CarCapability cap, double[] grip, double pace, double braking,
                                   double fades) {
        int n = line.size();
        double[] v = new double[n];
        double top = cap.topSpeed;
        for (int i = 0; i < n; i++) {
            double g = (grip == null ? 1.0 : grip[i]) * pace;
            double k = Math.abs(line.curvature[i]);
            v[i] = Math.min(top, cornerSpeed(cap, k, g, top, fades));
        }
        // 1 周がつながっているので、前後の伝搬を 2 周ぶん回す
        for (int round = 0; round < 2; round++) {
            for (int s = 0; s < n; s++) {
                int i = s;
                int j = (i + 1) % n;
                double g = (grip == null ? 1.0 : grip[i]) * pace * fade(fades, v[i]);
                double ds = line.segment[i];
                double room = frictionLeft(cap, line.curvature[i], v[i], g);
                double vj = Math.sqrt(v[i] * v[i] + 2.0 * ds * cap.accelAt(v[i]) * room);
                if (vj < v[j]) {
                    v[j] = vj;
                }
            }
        }
        for (int round = 0; round < 2; round++) {
            for (int s = n - 1; s >= 0; s--) {
                int i = s;
                int j = (i + 1) % n;
                double wet = fade(fades, v[j]);
                double g = (grip == null ? 1.0 : grip[j]) * pace * wet;
                double ds = line.segment[i];
                // 曲がりながらのブレーキは、摩擦円の計算どおりには効かない（車が少しでも線から外れると、
                // 戻すために横を余計に使う）。ブレーキの側は控えめに見積もる
                double room = frictionLeftBraking(cap, line.curvature[j], v[j], g);
                double decel = cap.brakeAt(v[j]) * braking * (grip == null ? 1.0 : grip[j]) * wet;
                // 下り坂では、重力のぶん止まりにくい（上りで楽になるぶんは、半分だけ当てにする）
                double pull = GRAVITY * line.slope[i];
                double net = Math.max(0.5, decel * room + (pull < 0.0 ? pull : pull * 0.5));
                double vi = Math.sqrt(v[j] * v[j] + 2.0 * ds * net);
                if (vi < v[i]) {
                    v[i] = vi;
                }
            }
        }
        return v;
    }

    /** 曲率 k の曲がりを回れる一番速い速度。横グリップが速度で変わるので、少し繰り返して詰める。 */
    static double cornerSpeed(CarCapability cap, double k, double gripScale, double top, double fades) {
        if (k < 1.0e-6) {
            return top;
        }
        double v = Math.sqrt(cap.lateralBase * gripScale / k);
        for (int it = 0; it < 6; it++) {
            double next = Math.sqrt(cap.lateralAt(v) * gripScale * fade(fades, v) / k);
            if (next > top) {
                return top;
            }
            v = 0.5 * (v + next);
        }
        return v;
    }

    /** 曲がりながら減速するときに、縦に使える割合（0〜1）。{@link #frictionLeft} より控えめ。 */
    private static double frictionLeftBraking(CarCapability cap, double curvature, double v, double gripScale) {
        double lat = v * v * Math.abs(curvature);
        double max = cap.lateralAt(v) * gripScale;
        if (max <= 1.0e-6) {
            return 0.0;
        }
        double r = Math.min(1.0, lat / max * TRAIL_MARGIN);
        return Math.max(0.15, 1.0 - r * r);
    }

    /** 横に使っているぶんを引いた、縦に使える割合（0〜1）。 */
    private static double frictionLeft(CarCapability cap, double curvature, double v, double gripScale) {
        double lat = v * v * Math.abs(curvature);
        double max = cap.lateralAt(v) * gripScale;
        if (max <= 1.0e-6) {
            return 0.0;
        }
        double r = lat / max;
        // 完全に使いきっていても少しは加減速できるようにしておく（でないと 0 に張り付いて進まない）
        return Math.max(0.15, Math.sqrt(Math.max(0.0, 1.0 - r * r)));
    }
}
