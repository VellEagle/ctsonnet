package com.velleagle.ctsonnet.ai;

/**
 * AI が走る線。1m 間隔の点で 1 周を表す。
 *
 * <p>点ごとに「中心線からの横のずれ」と、その点で左右へ動ける余地を持つ。
 * 追い抜きなどで線から外れるときは、この余地の中で動く。</p>
 */
public final class DrivingLine {
    public final Track track;
    /** 中心線からのずれ [m]。右が正。 */
    public final double[] offset;
    public final double[] x;
    public final double[] z;
    public final double[] y;
    /** 進む向き（ヨー角）[rad]。Kuruma と同じく、前 = (-sin, cos)。 */
    public final double[] heading;
    /** 曲率 [1/m]。正で右カーブ。 */
    public final double[] curvature;
    /** 点の間の距離 [m]。i から i+1 まで。 */
    public final double[] segment;
    /** 進む向きの傾き（上りで正。0.05 で 5% の上り）。 */
    public final double[] slope;
    /** 1 周の長さ [m]。 */
    public final double length;

    public DrivingLine(Track track, double[] offset) {
        this.track = track;
        this.offset = offset;
        int n = track.size();
        x = new double[n];
        z = new double[n];
        y = new double[n];
        for (int i = 0; i < n; i++) {
            x[i] = track.x[i] + track.rightX[i] * offset[i];
            z[i] = track.z[i] + track.rightZ[i] * offset[i];
            y[i] = track.y[i];
        }
        segment = new double[n];
        double total = 0.0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            segment[i] = Math.max(1.0e-3, Math.hypot(x[j] - x[i], z[j] - z[i]));
            total += segment[i];
        }
        length = total;
        slope = new double[n];
        for (int i = 0; i < n; i++) {
            // 坂はハーフブロックの段でできているので、前後 12 点の高さの差で見る
            int span = Math.min(12, n / 4);
            int a = (i - span + n) % n;
            int b = (i + span) % n;
            double dist = 0.0;
            for (int k = a; k != b; k = (k + 1) % n) {
                dist += segment[k];
            }
            slope[i] = dist > 1.0 ? Math.max(-0.25, Math.min(0.25, (y[b] - y[a]) / dist)) : 0.0;
        }
        heading = new double[n];
        for (int i = 0; i < n; i++) {
            int a = (i - 1 + n) % n;
            int b = (i + 1) % n;
            heading[i] = Math.atan2(-(x[b] - x[a]), z[b] - z[a]);
        }
        double[] raw = new double[n];
        for (int i = 0; i < n; i++) {
            // 3 点の円から曲率を出す。符号はヨー角が増える側（右）を正
            int a = (i - 2 + n) % n;
            int b = (i + 2) % n;
            double d = wrap(heading[b] - heading[a]);
            double s = segment[a] + segment[(a + 1) % n] + segment[i] + segment[(i + 1) % n];
            raw[i] = d / s;
        }
        // 細かいギザギザで速度計画が暴れないよう、軽くならす
        curvature = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = 0.0;
            for (int k = -2; k <= 2; k++) {
                sum += raw[((i + k) % n + n) % n];
            }
            curvature[i] = sum / 5.0;
        }
    }

    public int size() {
        return x.length;
    }

    /** 右へ動ける余地 [m]（この線から）。 */
    public double roomRight(int i) {
        return track.widthRight[i] - offset[i];
    }

    /** 左へ動ける余地 [m]（この線から）。 */
    public double roomLeft(int i) {
        return track.widthLeft[i] + offset[i];
    }

    public static double wrap(double angle) {
        while (angle > Math.PI) {
            angle -= 2.0 * Math.PI;
        }
        while (angle < -Math.PI) {
            angle += 2.0 * Math.PI;
        }
        return angle;
    }
}
