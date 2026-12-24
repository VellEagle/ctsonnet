package com.velleagle.ctsonnet.ai;

/**
 * コースの上をどれだけ進んだかを数える（周回・順位のため）。AI でもプレイヤーでも同じ数え方をする。
 *
 * <p>コースの中心線の点を、前回の近くから探して進みを足していく。スタートラインの後ろ
 * （グリッド）から始めた車は負の距離から始まるので、最初にスタートラインを越えた時点が 0m になる。</p>
 */
public final class LapTracker {
    private final Track track;
    private int index = -1;
    /** スタートラインからの通算の距離 [m]。 */
    private double distance;

    public LapTracker(Track track) {
        this.track = track;
    }

    /** いまの位置から数え始める。スタートラインの後ろにいれば負の距離から始める。 */
    public void start(double x, double z) {
        int n = track.size();
        index = nearest(x, z, 0, n);
        double d = index * track.spacing;
        // 後ろ半分にいれば、スタートラインの手前とみなす
        distance = index > n / 2 ? d - track.length() : d;
    }

    /** 位置を進める。通算の距離を返す。 */
    public double update(double x, double z) {
        int n = track.size();
        if (index < 0) {
            start(x, z);
            return distance;
        }
        int best = index;
        double bestD = dist2(index, x, z);
        for (int k = -20; k <= 60; k++) {
            int i = Math.floorMod(index + k, n);
            double d = dist2(i, x, z);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (bestD > 40.0 * 40.0) {
            // 大きく外れた（コースへ戻された、など）。全体から探し直すが、近道として数えないよう進みは足さない
            index = nearest(x, z, 0, n);
            return distance;
        }
        int step = best - index;
        if (step > n / 2) {
            step -= n;
        } else if (step < -n / 2) {
            step += n;
        }
        distance += step * track.spacing;
        index = best;
        return distance;
    }

    /** 車がコースの別の場所へ置き直された。近いほうの向きで、進みを足し引きする。 */
    public void moved(double x, double z) {
        int n = track.size();
        if (index < 0) {
            return;
        }
        int now = nearest(x, z, 0, n);
        int step = Math.floorMod(now - index, n);
        distance += (step > n / 2 ? step - n : step) * track.spacing;
        index = now;
    }

    public double distance() {
        return distance;
    }

    /** 終えた周の数（0 から）。 */
    public int lapsDone() {
        return distance < 0 ? 0 : (int) Math.floor(distance / track.length());
    }

    private int nearest(double x, double z, int from, int count) {
        int best = from;
        double bestD = Double.MAX_VALUE;
        for (int k = 0; k < count; k++) {
            int i = (from + k) % track.size();
            double d = dist2(i, x, z);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private double dist2(int i, double x, double z) {
        double dx = track.x[i] - x;
        double dz = track.z[i] - z;
        return dx * dx + dz * dz;
    }
}
