package com.velleagle.ctsonnet.ai;

/**
 * ワールドのブロックを読む窓口。ゲームの中では {@code WorldBlocks}、テストでは保存したワールドのデータが実装する。
 *
 * @param <K> ブロックの種類
 */
public interface BlockReader<K> {

    /**
     * 上から見て最初に見つかった固いブロック。
     *
     * @param top    上面の高さ
     * @param ground 芝生・土・砂など、自然の地面のブロックか
     */
    record Cell<K>(K kind, double top, boolean ground) {
    }

    /** (x, z) の列を fromY から toY まで下へ見て、最初の固いブロック。無ければ null。 */
    Cell<K> firstSolid(int x, int z, int fromY, int toY);
}
