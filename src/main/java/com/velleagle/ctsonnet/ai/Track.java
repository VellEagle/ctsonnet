package com.velleagle.ctsonnet.ai;

/**
 * コースの中心線と道幅。1m 間隔の点で 1 周を表す（最後の点の次は最初の点）。
 *
 * <p>向きの約束はマイクラ（Kuruma）と同じ。進行方向 (tx, tz) に対し、
 * 右は (-tz, tx)。オフセットは右が正。</p>
 */
public final class Track {
    public final double[] x;
    public final double[] z;
    public final double[] y;
    /** 右向きの単位ベクトル。 */
    public final double[] rightX;
    public final double[] rightZ;
    /** 中心線から右の端までの距離 [m]。 */
    public final double[] widthRight;
    /** 中心線から左の端までの距離 [m]。 */
    public final double[] widthLeft;
    /** 点の間隔 [m]。 */
    public final double spacing;
    /**
     * 路面に描かれたスタートの枠。前から順に {中心線の番号, 中心線から右への距離 [m]}（車の中心を置く場所）。
     * 枠が無ければ空。
     */
    public java.util.List<double[]> grid = java.util.List.of();
    /** ゲートの端で狭める前の、路面そのものの幅。 */
    double[] roadRight;
    double[] roadLeft;
    /** コーナーのきつさ（右コーナーで正、左で負、-1〜1）。0 なら、直線かゆるいコーナー。 */
    double[] tight;

    public Track(double[] x, double[] z, double[] y, double[] rightX, double[] rightZ,
                 double[] widthRight, double[] widthLeft, double spacing) {
        this.x = x;
        this.z = z;
        this.y = y;
        this.rightX = rightX;
        this.rightZ = rightZ;
        this.widthRight = widthRight;
        this.widthLeft = widthLeft;
        this.spacing = spacing;
    }

    public int size() {
        return x.length;
    }

    public double length() {
        return size() * spacing;
    }
}
