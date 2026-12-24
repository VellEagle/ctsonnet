package com.velleagle.ctsonnet.ai;

/**
 * 道幅の中で、曲がり方がいちばん緩くなる線（最小曲率ライン）を求める。
 *
 * <p>コーナーの外から入り、内側の頂点（クリップ）をかすめ、外へはらんで出ていく、
 * いわゆる「アウト・イン・アウト」が自然に出てくる。曲がりが緩いほど速く回れるので、
 * レーシングラインのよい近似になる。</p>
 *
 * <p>計算は粗い間隔から細かい間隔へ順に詰めていく。いきなり 1m 間隔で解くと、
 * 長い直線の上の点がなかなか落ち着かないため。</p>
 */
public final class RacingLine {

    private RacingLine() {
    }

    /**
     * @param margin 路面の端から空けておく距離 [m]（車の半幅＋余裕）
     */
    public static double[] optimize(Track track, double margin) {
        int n = track.size();
        double[] lo = new double[n];
        double[] hi = new double[n];
        for (int i = 0; i < n; i++) {
            lo[i] = -track.widthLeft[i] + margin;
            hi[i] = track.widthRight[i] - margin;
            if (lo[i] > hi[i]) {
                double mid = (lo[i] + hi[i]) * 0.5;
                lo[i] = mid;
                hi[i] = mid;
            }
        }
        double[] offset = new double[n];
        for (int i = 0; i < n; i++) {
            offset[i] = Math.max(lo[i], Math.min(hi[i], 0.0));
        }
        // 粗い間隔から細かい間隔へ。点は 1 周に<b>等間隔</b>に取る（1 周の点の数が間隔で割り切れないとき、
        // 継ぎ目＝スタートラインのところだけ間が空いて、そこで線が曲がっていた）
        int[] strides = {8, 4, 2, 1};
        int[] iterations = {1500, 800, 500, 400};
        for (int level = 0; level < strides.length; level++) {
            int m = n / strides[level];
            if (m < 12) {
                continue;
            }
            int[] idx = new int[m];
            for (int k = 0; k < m; k++) {
                idx[k] = (int) Math.round((double) k * n / m) % n;
            }
            solve(track, offset, lo, hi, idx, iterations[level]);
            if (m < n) {
                // 選んだ点の間を直線で埋める（次の細かさの出発点）
                for (int k = 0; k < m; k++) {
                    int a = idx[k];
                    int b = idx[(k + 1) % m];
                    int span = Math.floorMod(b - a, n);
                    for (int j = 1; j < span; j++) {
                        int i = (a + j) % n;
                        double t = (double) j / span;
                        offset[i] = clamp(offset[a] + (offset[b] - offset[a]) * t, lo[i], hi[i]);
                    }
                }
            }
        }
        return offset;
    }

    /**
     * idx の点だけを使って、曲がり（2 階差分）の 2 乗の和を小さくする。
     * 各点を、前後 2 点ずつから決まる「いちばん曲がらない位置」へ寄せ、道幅で切る。
     */
    private static void solve(Track track, double[] offset, double[] lo, double[] hi, int[] idx, int iterations) {
        int m = idx.length;
        double[] px = new double[m];
        double[] pz = new double[m];
        for (int k = 0; k < m; k++) {
            int i = idx[k];
            px[k] = track.x[i] + track.rightX[i] * offset[i];
            pz[k] = track.z[i] + track.rightZ[i] * offset[i];
        }
        // 点の間隔は、曲がりの内側では詰まり、外側では広がる。そのまま 2 階差分を比べると、点が詰まるぶん
        // 内側ほど「曲がっていない」ことになって、ヘアピンの内側に張り付いた小回りの線ができてしまう。
        // 間隔の 3 乗で割って、本当の曲率の 2 乗を道のりで足したものにそろえる
        double[] weight = new double[m];
        double relax = 1.6;
        for (int it = 0; it < iterations; it++) {
            double change = 0.0;
            if (it % 20 == 0) {
                weigh(px, pz, weight);
            }
            for (int k = 0; k < m; k++) {
                int i = idx[k];
                int a2 = (k - 2 + m) % m;
                int a1 = (k - 1 + m) % m;
                int b1 = (k + 1) % m;
                int b2 = (k + 2) % m;
                double wa = weight[a1];
                double wk = weight[k];
                double wb = weight[b1];
                double all = wa + 4 * wk + wb;
                double qx = (wa * (2 * px[a1] - px[a2]) + 2 * wk * (px[a1] + px[b1]) + wb * (2 * px[b1] - px[b2])) / all;
                double qz = (wa * (2 * pz[a1] - pz[a2]) + 2 * wk * (pz[a1] + pz[b1]) + wb * (2 * pz[b1] - pz[b2])) / all;
                double target = (qx - track.x[i]) * track.rightX[i] + (qz - track.z[i]) * track.rightZ[i];
                double next = clamp(offset[i] + relax * (target - offset[i]), lo[i], hi[i]);
                change = Math.max(change, Math.abs(next - offset[i]));
                offset[i] = next;
                px[k] = track.x[i] + track.rightX[i] * next;
                pz[k] = track.z[i] + track.rightZ[i] * next;
            }
            if (change < 1.0e-4) {
                break;
            }
        }
    }

    /** 点ごとの重み（前後の間隔の平均の -3 乗。全体の平均が 1 くらいになるようにそろえる）。 */
    private static void weigh(double[] px, double[] pz, double[] weight) {
        int m = px.length;
        double[] gap = new double[m];
        double mean = 0.0;
        for (int k = 0; k < m; k++) {
            int b = (k + 1) % m;
            gap[k] = Math.hypot(px[b] - px[k], pz[b] - pz[k]);
            mean += gap[k] / m;
        }
        for (int k = 0; k < m; k++) {
            double ds = (gap[k] + gap[(k - 1 + m) % m]) * 0.5 / Math.max(1.0e-6, mean);
            weight[k] = 1.0 / Math.pow(clamp(ds, 0.35, 3.0), 3.0);
        }
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
