package com.velleagle.ctsonnet.ai;

import java.util.Random;

/**
 * AI ドライバーの個性。同じ車・同じコースでも、人によって走りが少しずつ違う。
 *
 * @param name        表示名
 * @param pace        グリップをどこまで使うか（1.0 で限界いっぱい）
 * @param braking     ブレーキの踏み込みの深さ（1.0 で限界いっぱい。小さいほど早めに、浅く踏む）
 * @param lineFaith   レーシングラインへの忠実さ（1.0 で最小曲率ラインそのもの、0 で道の真ん中）
 * @param lineBias    ライン全体の左右の癖 [m]。右が正
 * @param consistency 毎周の走りのばらつきの小ささ（1.0 で毎周同じ）
 * @param smoothness  ハンドル操作の滑らかさ（大きいほどゆっくり切る）
 * @param aggression  追い抜きの積極さ（0〜1）
 * @param seed        周ごとのばらつきに使う乱数の種
 */
public record Personality(String name, double pace, double braking, double lineFaith, double lineBias,
                          double consistency, double smoothness, double aggression, long seed) {

    /** 難易度 0〜1 から、個性を少しずつ散らして作る。 */
    public static Personality random(String name, double difficulty, long seed) {
        Random r = new Random(seed);
        double d = Math.max(0.0, Math.min(1.0, difficulty));
        double pace = 0.80 + 0.17 * d + gauss(r, 0.012);
        double braking = 0.82 + 0.14 * d + gauss(r, 0.015);
        double lineFaith = 0.70 + 0.28 * d + gauss(r, 0.04);
        double lineBias = gauss(r, 0.25);
        double consistency = 0.80 + 0.18 * d + gauss(r, 0.03);
        double smoothness = 1.0 + gauss(r, 0.15);
        double aggression = 0.3 + 0.5 * r.nextDouble();
        return new Personality(name, clamp(pace, 0.7, 0.985), clamp(braking, 0.75, 0.97),
                clamp(lineFaith, 0.5, 1.0), clamp(lineBias, -0.6, 0.6),
                clamp(consistency, 0.6, 1.0), clamp(smoothness, 0.7, 1.4), aggression, r.nextLong());
    }

    private static double gauss(Random r, double sigma) {
        return r.nextGaussian() * sigma;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
