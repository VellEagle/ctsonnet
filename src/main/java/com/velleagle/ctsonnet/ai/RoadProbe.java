package com.velleagle.ctsonnet.ai;

/**
 * 路面を調べる窓口。
 *
 * <p>ライン生成はマイクラに依存しない作りにしてあり、ブロックを読むのはこの窓口の実装だけ。
 * ゲーム内では {@link RoadSurface} がワールドのブロックを読み、テストでは計算で作った
 * 架空のコースを返す。</p>
 */
public interface RoadProbe {

    /**
     * (x, z) の列で、高さ nearY の近くにある「路面の上面」の高さ [m]。
     * 路面が無ければ {@link Double#NaN}。
     *
     * @param x     ブロックの X
     * @param z     ブロックの Z
     * @param nearY この高さに近い路面を探す（立体交差の上下を取り違えないため）
     */
    double surfaceY(int x, int z, double nearY);

    /**
     * 路面ではないが、上を走れる固いブロック（白線・塗装・継ぎ目など。芝生や土は除く）の上面の高さ [m]。
     * 無ければ {@link Double#NaN}。
     */
    default double paintY(int x, int z, double nearY) {
        return Double.NaN;
    }

    /** 種類に関係なく、いちばん上の固いブロックの上面の高さ [m]。無ければ {@link Double#NaN}。壁や段差を見分けるのに使う。 */
    default double topY(int x, int z, double nearY) {
        return Double.NaN;
    }
}
