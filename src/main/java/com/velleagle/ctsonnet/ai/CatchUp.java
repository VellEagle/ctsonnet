package com.velleagle.ctsonnet.ai;

/**
 * レースで集団がばらけすぎないようにする（キャッチアップ）。
 *
 * <p>前の車から大きく離された車は少しだけ攻め、2 位以下を大きく引き離した先頭は少しだけ控える。
 * 強さ 1.0 で、速さの差はせいぜい 3% ほど。グランツーリスモのように、集団でのバトルが続きやすくなる。</p>
 */
public final class CatchUp {

    private CatchUp() {
    }

    /**
     * @param gapAheadSeconds  前の車（順位が 1 つ上の車）との差 [s]。先頭なら負の値
     * @param gapBehindSeconds 後ろの車との差 [s]。最後尾なら負の値
     * @param strength         0〜1
     * @return 目標速度に掛ける倍率
     */
    public static double scale(double gapAheadSeconds, double gapBehindSeconds, double strength) {
        double s = 1.0;
        if (gapAheadSeconds > 0.5) {
            s += Math.min(0.03, (gapAheadSeconds - 0.5) * 0.02) * strength;
        } else if (gapAheadSeconds < 0.0 && gapBehindSeconds > 1.0) {
            s -= Math.min(0.03, (gapBehindSeconds - 1.0) * 0.012) * strength;
        }
        return s;
    }
}
