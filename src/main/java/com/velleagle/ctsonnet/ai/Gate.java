package com.velleagle.ctsonnet.ai;

/**
 * コースのライン（スタートライン、チェックポイント）1 本。Kuruma の CourseLine を写したもの。
 *
 * @param ax       端点 A の X
 * @param az       端点 A の Z
 * @param bx       端点 B の X
 * @param bz       端点 B の Z
 * @param y        路面の高さの目安
 * @param forwardX 正しい通過方向の X 成分
 * @param forwardZ 正しい通過方向の Z 成分
 */
public record Gate(double ax, double az, double bx, double bz, double y, double forwardX, double forwardZ) {

    public double centerX() {
        return (ax + bx) * 0.5;
    }

    public double centerZ() {
        return (az + bz) * 0.5;
    }

    /** ラインに沿った向き（単位ベクトル）。A から B へ。 */
    public double[] alongDirection() {
        double dx = bx - ax;
        double dz = bz - az;
        double len = Math.hypot(dx, dz);
        if (len < 1.0e-6) {
            // 幅の無いラインは、通過方向に垂直な向きにしておく
            return new double[]{forwardZ, -forwardX};
        }
        return new double[]{dx / len, dz / len};
    }

    /** 通過方向（単位ベクトル）。 */
    public double[] forward() {
        double len = Math.hypot(forwardX, forwardZ);
        if (len < 1.0e-6) {
            return new double[]{0.0, 1.0};
        }
        return new double[]{forwardX / len, forwardZ / len};
    }
}
