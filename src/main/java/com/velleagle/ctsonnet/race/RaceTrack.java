package com.velleagle.ctsonnet.race;

import com.velleagle.ctsonnet.ai.Track;

/**
 * コース 1 つぶんの、AI のための下ごしらえ（中心線・道幅・レーシングライン）。
 *
 * @param course      コース名
 * @param dimension   次元の名前
 * @param track       中心線と道幅
 * @param gates       ゲート（スタートラインと、順番どおりのチェックポイント）が中心線のどの点にあるか
 * @param optimal     レーシングライン（中心線からのずれ）
 * @param fingerprint 作ったときのラインの置き方。変わっていたら作り直す
 * @param roadBlocks  路面と見なしたブロックの名前（表示用）
 * @param buildMillis 作るのにかかった時間
 */
public record RaceTrack(String course, String dimension, Track track, int[] gates, double[] optimal, int fingerprint,
                        java.util.List<String> roadBlocks, long buildMillis) {
}
