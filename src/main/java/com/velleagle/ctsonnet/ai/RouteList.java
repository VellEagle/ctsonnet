package com.velleagle.ctsonnet.ai;

import java.util.ArrayList;
import java.util.List;

/**
 * 画面に出す、コースのルートの一覧（サーバーから届く）。
 *
 * @param course コースの名前
 * @param start  スタートライン
 * @param map    路面の図
 */
public record RouteList(String course, Gate start, CourseSurvey.RoadMap map, List<Option> options) {

    /** 線の点と点の間隔 [m]。 */
    private static final int LINE_STEP = 3;

    /**
     * ルート 1 つ。
     *
     * @param length 1 周の長さ [m]
     * @param line   道の真ん中の線 {x, z, x, z, …}
     * @param gates  チェックポイント（スタートラインは含めない）
     */
    public record Option(int length, float[] line, List<Gate> gates) {
    }

    public static RouteList of(String course, Gate start, CourseSurvey survey, List<CourseSurvey.Candidate> candidates) {
        List<Option> options = new ArrayList<>();
        for (CourseSurvey.Candidate candidate : candidates) {
            Track track = candidate.track();
            int n = track.size() / LINE_STEP;
            float[] line = new float[n * 2];
            for (int i = 0; i < n; i++) {
                line[i * 2] = (float) track.x[i * LINE_STEP];
                line[i * 2 + 1] = (float) track.z[i * LINE_STEP];
            }
            options.add(new Option((int) Math.round(track.length()), line,
                    List.copyOf(candidate.gates().subList(1, candidate.gates().size()))));
        }
        return new RouteList(course, start, survey.map(candidates), options);
    }
}
