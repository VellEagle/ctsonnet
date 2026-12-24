package com.velleagle.ctsonnet.ai;

import java.util.List;

/**
 * AI がゲート（チェックポイント・スタートライン）を<b>取りこぼしていないか</b>を見張る。
 *
 * <p>Kuruma はチェックポイントを順番に通らないと周回を数えない。ぶつけられてコースの外を回った・
 * 復帰した場所がチェックポイントの先だった・となりの道へ飛ばされた、などで 1 本でも取りこぼすと、
 * その車はまる 1 周よけいに走ることになる（＝全員がゴールするまで長く待たされる）。</p>
 *
 * <p>何本通ったかは Kuruma からの知らせで数える（{@link #passed}・{@link #lapDone}）。AI のいる場所が
 * 「次に通るはずのゲート」より先なのに知らせが来ていなければ、取りこぼしたとみなす。
 * 呼ぶ側は {@link #returnIndex} の場所（そのゲートの手前）へ車を戻す。</p>
 */
public final class GateWatch {

    /** ゲートのどれだけ先まで行ったら調べ始めるか [m]。 */
    private static final double MARGIN = 6.0;
    /** ゲートの手前どれだけのところへ戻すか [m]。 */
    public static final double RETURN_DISTANCE = 14.0;
    /** 前のゲートより後ろにいても、おかしいとは見なさない距離 [m]（復帰で少し戻されたとき）。 */
    private static final double BACK_SLACK = 100.0;
    /** 知らせが届くまで待つティック数。 */
    private static final int CONFIRM_TICKS = 6;
    /** 同じゲートへ戻すのは何回までか（ゲートが路面に無いなど、何度戻しても通れないとき用）。 */
    private static final int MAX_RETRIES = 3;

    private final int n;
    private final double spacing;
    /** ゲートがある中心線の点。0 番がスタートライン。 */
    private final int[] gates;

    /** 次に通るはずのゲート。0 ならスタートライン。 */
    private int next;
    /** 次のゲートの手前を走っているところを見たか。 */
    private boolean approached;
    /** チェックポイントの無いコースで、グリッドから最初にスタートラインを越えるまで（知らせが来ない）。 */
    private boolean fromGrid = true;
    private int suspicion;
    private int retries;

    public GateWatch(Track track, List<Gate> gateList) {
        this(track, indices(track, gateList));
    }

    public GateWatch(Track track, int[] gates) {
        this.n = track.size();
        this.spacing = track.spacing;
        this.gates = gates;
        this.next = gates.length > 1 ? 1 : 0;
    }

    /** チェックポイントを通った。{@code count} はこの周で通った本数。 */
    public void passed(int count) {
        advance(count + 1 < gates.length ? count + 1 : 0);
    }

    /** 1 周終わった（スタートラインを通った）。 */
    public void lapDone() {
        advance(gates.length > 1 ? 1 : 0);
    }

    private void advance(int gate) {
        next = gate;
        approached = false;
        fromGrid = false;
        suspicion = 0;
        retries = 0;
    }

    /** 次に通るはずのゲートの番号（0 はスタートライン）。 */
    public int next() {
        return next;
    }

    /**
     * 毎ティック。{@code index} は AI のいる中心線の点。
     *
     * @return 次のゲートを取りこぼした（手前へ戻すこと）
     */
    public boolean missed(int index) {
        double ahead = ahead(index);
        double lap = n * spacing;
        double back = lap - ahead;
        boolean past;
        if (gates.length > 1) {
            double leg = leg();
            if (back <= leg) {
                // 前のゲートと次のゲートの間。ふつうに走っている
                approached = true;
                suspicion = 0;
                return false;
            }
            past = approached && ahead > MARGIN && back > leg + slack(leg);
        } else {
            // ゲートがスタートラインだけのコース。通ったすぐ先にいるのに、周回が数えられていないか
            if (back < lap * 0.5) {
                // 通った知らせは、中心線の点の上ではまだ 1〜2m 手前のうちに届くことがある。
                // そこで数え直すと、通ったばかりのラインを取りこぼしたことにしてしまう
                approached |= back > 20.0;
                suspicion = 0;
                return false;
            }
            past = approached && ahead > MARGIN && ahead < 80.0;
            if (past && fromGrid) {
                // グリッドから最初に越えたときは、周回として数えられない（知らせも来ない）
                fromGrid = false;
                approached = false;
                return false;
            }
        }
        if (!past) {
            suspicion = 0;
            return false;
        }
        if (++suspicion < CONFIRM_TICKS || retries >= MAX_RETRIES) {
            return false;
        }
        suspicion = 0;
        retries++;
        return true;
    }

    /** 前のゲートから次のゲートまでの長さ [m]。 */
    private double leg() {
        int previous = gates[Math.floorMod(next - 1, gates.length)];
        return Math.max(1, Math.floorMod(gates[next] - previous, n)) * spacing;
    }

    private double slack(double leg) {
        return Math.min(BACK_SLACK, (n * spacing - leg) * 0.5);
    }

    /** 取りこぼしたゲートの手前の点。 */
    public int returnIndex() {
        return Math.floorMod(gates[next] - (int) Math.round(RETURN_DISTANCE / spacing), n);
    }

    /**
     * コースへ戻す場所として {@code index} を使ってよいか。次のゲートを越えた先なら、その手前へ直す。
     */
    public int clampReturn(int index) {
        if (!approached) {
            // グリッドから出て、まだ最初のゲートの手前まで来ていない
            return index;
        }
        double back = n * spacing - ahead(index);
        boolean before;
        if (gates.length > 1) {
            double leg = leg();
            before = back >= RETURN_DISTANCE * 0.5 && back <= leg + slack(leg);
        } else {
            before = fromGrid || n * spacing - back >= 80.0;
        }
        return before ? index : returnIndex();
    }

    /** 次のゲートから、進む向きにどれだけ先にいるか [m]（0〜1 周）。手前にいれば 1 周に近い値。 */
    private double ahead(int index) {
        return Math.floorMod(index - gates[next], n) * spacing;
    }

    /**
     * ゲートが中心線を横切る点。コースの順番どおりに探すので、立体交差や、となり合った道があっても取り違えない。
     */
    public static int[] indices(Track track, List<Gate> gateList) {
        int n = track.size();
        int[] out = new int[gateList.size()];
        int from = 0;
        for (int g = 0; g < out.length; g++) {
            Gate gate = gateList.get(g);
            double[] fwd = gate.forward();
            int best = -1;
            double bestD = Double.MAX_VALUE;
            int begin = g == 0 ? -40 : from + 1;
            int count = g == 0 ? n : n - from - 1;
            for (int k = 0; k < count; k++) {
                int i = Math.floorMod(begin + k, n);
                int j = (i + 1) % n;
                double tx = track.x[j] - track.x[i];
                double tz = track.z[j] - track.z[i];
                if (tx * fwd[0] + tz * fwd[1] <= 0.0 || Math.abs(track.y[i] - gate.y()) > 5.0) {
                    continue;
                }
                double d = distance(gate, track.x[i], track.z[i]);
                if (d < bestD - 1.0e-6) {
                    bestD = d;
                    best = i;
                }
                if (bestD < 1.0 && d > bestD + 8.0) {
                    // 順番に見ていって最初に横切ったところで決める
                    break;
                }
            }
            out[g] = best < 0 ? Math.floorMod(from + 1, n) : best;
            from = g == 0 ? 0 : out[g];
        }
        return out;
    }

    /** 点からゲートの線（線分）までの距離。 */
    private static double distance(Gate gate, double x, double z) {
        double dx = gate.bx() - gate.ax();
        double dz = gate.bz() - gate.az();
        double len2 = dx * dx + dz * dz;
        double t = len2 <= 0.0 ? 0.0
                : Math.max(0.0, Math.min(1.0, ((x - gate.ax()) * dx + (z - gate.az()) * dz) / len2));
        return Math.hypot(x - gate.ax() - dx * t, z - gate.az() - dz * t);
    }
}
