package com.velleagle.ctsonnet.ai;

import com.jdmmc.kurumamod.physics.CarSpec;

/**
 * 車の性能。AI に車を渡したとき、Kuruma の物理でその車を実際に走らせて測る。
 *
 * <ul>
 *   <li>加速 … 全開で 0 から最高速まで</li>
 *   <li>減速 … 最高速から全制動</li>
 *   <li>横グリップ … 円を回るテスト（スキッドパッド）を、小さい円と大きい円で。
 *       2 つの円の差から、ダウンフォースで増えるぶんも分かる</li>
 * </ul>
 *
 * <p>カーパックの車でも、セッティングを変えた車でも、同じ手順で測れる。</p>
 */
public final class CarCapability {

    /** 速度の表の刻み [m/s]。 */
    public static final double BIN = 1.0;

    /** 全開での加速度 [m/s²]。添字は速度 / BIN。 */
    public final double[] accel;
    /** 全制動での減速度 [m/s²]（正の値）。 */
    public final double[] brake;
    /** 横加速度の限界 = lateralBase + lateralAero × v²。 */
    public final double lateralBase;
    public final double lateralAero;
    private static final double[] SKIDPAD_RADII = {20.0, 60.0, 150.0, 350.0};

    /** 最高速 [m/s]。 */
    public final double topSpeed;

    public CarCapability(double[] accel, double[] brake, double lateralBase, double lateralAero, double topSpeed) {
        this.accel = accel;
        this.brake = brake;
        this.lateralBase = lateralBase;
        this.lateralAero = lateralAero;
        this.topSpeed = topSpeed;
    }

    public double accelAt(double v) {
        return lookup(accel, v);
    }

    public double brakeAt(double v) {
        return lookup(brake, v);
    }

    public double lateralAt(double v) {
        // 負の係数（高速で苦しくなる車）でも、ある程度より下へは落とさない
        return Math.max(lateralBase * 0.6, lateralBase + lateralAero * v * v);
    }

    private static double lookup(double[] table, double v) {
        double f = Math.max(0.0, v / BIN);
        int i = (int) f;
        if (i >= table.length - 1) {
            return table[table.length - 1];
        }
        double t = f - i;
        return table[i] * (1 - t) + table[i + 1] * t;
    }

    /** 測る。数百ミリ秒かかるので、サーバーのメインスレッドでは呼ばないこと。 */
    public static CarCapability measure(CarSpec spec) {
        // ---- 加速 ----
        FlatSim sim = new FlatSim(spec);
        int bins = 120;
        double[] sum = new double[bins];
        int[] cnt = new int[bins];
        double prev = 0.0;
        double top = 0.0;
        int still = 0;
        for (int t = 0; t < 20 * 90; t++) {
            sim.tick(AiDriver.pedals(spec, sim.state, 1.0, 0.0, 0.0));
            double v = sim.state.forwardSpeed;
            double a = (v - prev) / FlatSim.TICK;
            prev = v;
            int b = (int) (v / BIN);
            if (b >= 0 && b < bins) {
                sum[b] += a;
                cnt[b]++;
            }
            top = Math.max(top, v);
            if (a < 0.05) {
                if (++still > 40) {
                    break;
                }
            } else {
                still = 0;
            }
        }
        double[] accel = new double[bins];
        double last = 0.0;
        for (int b = bins - 1; b >= 0; b--) {
            if (cnt[b] > 0) {
                last = Math.max(0.0, sum[b] / cnt[b]);
                break;
            }
        }
        double carry = 0.0;
        for (int b = 0; b < bins; b++) {
            if (cnt[b] > 0) {
                carry = Math.max(0.0, sum[b] / cnt[b]);
            } else if (b * BIN > top) {
                carry = 0.0;
            }
            accel[b] = carry;
        }
        // 最初のビンは発進のもたつきで小さく出るので、次のビンで補う
        if (bins > 2 && accel[0] < accel[1]) {
            accel[0] = accel[1];
        }
        if (last == 0.0 && top > 1.0) {
            // 何も測れなかった（ありえないが念のため）
            java.util.Arrays.fill(accel, 3.0);
        }

        // ---- 減速 ----
        double[] bsum = new double[bins];
        int[] bcnt = new int[bins];
        prev = sim.state.forwardSpeed;
        for (int t = 0; t < 20 * 30 && sim.state.forwardSpeed > 0.5; t++) {
            sim.tick(AiDriver.pedals(spec, sim.state, 0.0, 1.0, 0.0));
            double v = sim.state.forwardSpeed;
            double a = (prev - v) / FlatSim.TICK;
            prev = v;
            int b = (int) (v / BIN);
            if (b >= 0 && b < bins) {
                bsum[b] += a;
                bcnt[b]++;
            }
        }
        double[] brake = new double[bins];
        double fallback = 7.0;
        for (int b = 0; b < bins; b++) {
            if (bcnt[b] > 0) {
                fallback = Math.max(1.0, bsum[b] / bcnt[b]);
            }
            brake[b] = fallback;
        }
        // 低速のビンは停止間際の値でぶれるので、上のビンから埋める
        for (int b = 0; b < 4 && b + 4 < bins; b++) {
            brake[b] = brake[4];
        }

        // ---- 横グリップ（スキッドパッド） ----
        // 半径の違う 3 つの円で測り、「横加速度 = 基本 + 係数 × 速度²」を当てはめる。
        // 係数はダウンフォースがあれば正、タイヤが高速で苦しくなる車なら負になる
        double[] radii = SKIDPAD_RADII;
        double[] vs2 = new double[radii.length];
        double[] lat = new double[radii.length];
        for (int k = 0; k < radii.length; k++) {
            double v = skidpad(spec, radii[k], top);
            vs2[k] = v * v;
            lat[k] = v * v / radii[k];
        }
        double meanX = 0;
        double meanY = 0;
        for (int k = 0; k < radii.length; k++) {
            meanX += vs2[k];
            meanY += lat[k];
        }
        meanX /= radii.length;
        meanY /= radii.length;
        double sxx = 0;
        double sxy = 0;
        for (int k = 0; k < radii.length; k++) {
            sxx += (vs2[k] - meanX) * (vs2[k] - meanX);
            sxy += (vs2[k] - meanX) * (lat[k] - meanY);
        }
        double aero = sxx > 1.0e-6 ? sxy / sxx : 0.0;
        double base = meanY - aero * meanX;
        // 小さい円での実測より上には見積もらない（当てはめの誤差で、低速の横グリップを盛らないため）
        base = Math.min(base, lat[0] * 1.03);
        if (base < 2.0) {
            base = Math.max(2.0, lat[0]);
            aero = 0.0;
        }
        return new CarCapability(accel, brake, base, aero, Math.max(5.0, top));
    }

    /**
     * 半径 radius の円を、だんだん速く回らせて、回りきれる一番速い速度 [m/s] を探す。
     */
    private static double skidpad(CarSpec spec, double radius, double top) {
        Track circle = circleTrack(radius);
        DrivingLine line = new DrivingLine(circle, new double[circle.size()]);
        double lo = 4.0;
        double hi = Math.max(lo + 1.0, Math.min(top, Math.sqrt(radius * 9.81 * 3.0)));
        for (int it = 0; it < 9; it++) {
            double v = (lo + hi) * 0.5;
            if (holds(spec, line, v)) {
                lo = v;
            } else {
                hi = v;
            }
        }
        return lo;
    }

    /** 速度 v で円の上を回り続けられたか。 */
    private static boolean holds(CarSpec spec, DrivingLine line, double v) {
        FlatSim sim = new FlatSim(spec);
        // まず直線で速度を乗せる（ギアや車輪の回転も含めて、走っている状態を作るため）
        for (int t = 0; t < 20 * 60 && sim.state.forwardSpeed < v; t++) {
            sim.tick(AiDriver.pedals(spec, sim.state, 1.0, 0.0, 0.0));
        }
        for (int t = 0; t < 10; t++) {
            sim.tick(AiDriver.pedals(spec, sim.state, 0.3, 0.0, 0.0));
        }
        if (sim.state.forwardSpeed < v * 0.95) {
            return false;
        }
        // 円の上へ置き直す（向きと位置だけ。速度・回転・ギアはそのまま）
        sim.x = line.x[0];
        sim.z = line.z[0];
        sim.state.yaw = line.heading[0];
        sim.state.lateralSpeed = 0.0;
        sim.state.yawRate = 0.0;
        AiDriver driver = AiDriver.forTest(spec, line, v);
        double settled = 0.0;
        for (int t = 0; t < 20 * 10; t++) {
            sim.tick(driver.drive(sim.state, sim.x, sim.z, java.util.List.of()));
            double err = Math.abs(driver.lateralError());
            if (t > 20 * 4) {
                if (err > 1.5 || Math.abs(sim.state.slipAngle()) > 0.25) {
                    return false;
                }
                settled += FlatSim.TICK;
            } else if (err > 6.0) {
                return false;
            }
        }
        // 速度が出せていなければ（パワー不足）回れたとは言わない
        return settled > 0.0 && sim.speed() > v * 0.93;
    }

    private static Track circleTrack(double radius) {
        int n = (int) Math.round(2 * Math.PI * radius);
        double[] x = new double[n];
        double[] z = new double[n];
        double[] y = new double[n];
        double[] rx = new double[n];
        double[] rz = new double[n];
        double[] w = new double[n];
        for (int i = 0; i < n; i++) {
            // 左回りの円。曲率の符号は DrivingLine が向きから求めるので、どちら回りでもよい
            double a = -2 * Math.PI * i / n;
            x[i] = radius * Math.cos(a);
            z[i] = radius * Math.sin(a);
            double tx = Math.sin(a);
            double tz = -Math.cos(a);
            rx[i] = -tz;
            rz[i] = tx;
            w[i] = 8.0;
        }
        return new Track(x, z, y, rx, rz, w, w.clone(), 2 * Math.PI * radius / n);
    }
}
