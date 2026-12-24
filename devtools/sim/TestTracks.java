import com.velleagle.ctsonnet.ai.*;
import java.util.*;

/** テスト用の架空サーキット。中心線（制御点を通る閉じたスプライン）と道幅から路面を作る。 */
public class TestTracks {
    public final String name;
    public final double[] cx, cz; // 細かい中心線
    public final double halfWidth;
    final int minX, minZ, w, h;
    final boolean[] mask;
    public final List<Gate> gates = new ArrayList<>();

    public TestTracks(String name, double[][] ctrl, double width, int[] gateAt, boolean reverse) {
        this.name = name;
        this.halfWidth = width / 2;
        List<double[]> pts = new ArrayList<>();
        int n = ctrl.length;
        for (int i = 0; i < n; i++) {
            double[] p0 = ctrl[(i - 1 + n) % n], p1 = ctrl[i], p2 = ctrl[(i + 1) % n], p3 = ctrl[(i + 2) % n];
            for (int k = 0; k < 60; k++) {
                double t = k / 60.0, t2 = t * t, t3 = t2 * t;
                double x = 0.5 * (2 * p1[0] + (-p0[0] + p2[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3);
                double z = 0.5 * (2 * p1[1] + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3);
                pts.add(new double[]{x, z});
            }
        }
        if (reverse) Collections.reverse(pts);
        cx = new double[pts.size()];
        cz = new double[pts.size()];
        double mnx = 1e9, mnz = 1e9, mxx = -1e9, mxz = -1e9;
        for (int i = 0; i < pts.size(); i++) {
            cx[i] = pts.get(i)[0];
            cz[i] = pts.get(i)[1];
            mnx = Math.min(mnx, cx[i]); mxx = Math.max(mxx, cx[i]);
            mnz = Math.min(mnz, cz[i]); mxz = Math.max(mxz, cz[i]);
        }
        minX = (int) Math.floor(mnx - width - 4);
        minZ = (int) Math.floor(mnz - width - 4);
        w = (int) Math.ceil(mxx + width + 4) - minX;
        h = (int) Math.ceil(mxz + width + 4) - minZ;
        mask = new boolean[w * h];
        // 中心線からの距離で路面を塗る
        double r = halfWidth;
        for (int i = 0; i < cx.length; i++) {
            int j = (i + 1) % cx.length;
            int x0 = (int) Math.floor(Math.min(cx[i], cx[j]) - r - 1), x1 = (int) Math.ceil(Math.max(cx[i], cx[j]) + r + 1);
            int z0 = (int) Math.floor(Math.min(cz[i], cz[j]) - r - 1), z1 = (int) Math.ceil(Math.max(cz[i], cz[j]) + r + 1);
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
                double d = segDist(x + 0.5, z + 0.5, cx[i], cz[i], cx[j], cz[j]);
                if (d <= r) mask[(x - minX) + (z - minZ) * w] = true;
            }
        }
        for (int gi : gateAt) {
            int i = (int) ((long) gi * cx.length / 1000);
            int a = (i - 1 + cx.length) % cx.length, b = (i + 1) % cx.length;
            double tx = cx[b] - cx[a], tz = cz[b] - cz[a], l = Math.hypot(tx, tz);
            tx /= l; tz /= l;
            double rx = -tz, rz = tx;
            // ゲートは道幅より少し狭く、わざと中心からずらして置く（人が置いたように）
            double off = 1.5, half = halfWidth * 0.8;
            gates.add(new Gate(cx[i] + rx * (off - half), cz[i] + rz * (off - half), cx[i] + rx * (off + half), cz[i] + rz * (off + half), 64, tx, tz));
        }
    }

    static double segDist(double px, double pz, double ax, double az, double bx, double bz) {
        double dx = bx - ax, dz = bz - az, l2 = dx * dx + dz * dz;
        double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (pz - az) * dz) / l2));
        return Math.hypot(px - ax - dx * t, pz - az - dz * t);
    }

    public boolean onRoad(double x, double z) {
        int ix = (int) Math.floor(x) - minX, iz = (int) Math.floor(z) - minZ;
        return ix >= 0 && iz >= 0 && ix < w && iz < h && mask[ix + iz * w];
    }

    public RoadProbe probe() {
        return (x, z, nearY) -> onRoad(x, z) ? 64.0 : Double.NaN;
    }

    public static List<TestTracks> all() {
        List<TestTracks> list = new ArrayList<>();
        // 1. ヘアピンとシケインのある周回路
        list.add(new TestTracks("hairpin", new double[][]{
                {0, 0}, {250, 0}, {330, 40}, {330, 110}, {270, 130}, {200, 110}, {160, 140}, {130, 120}, {100, 150},
                {40, 220}, {-40, 210}, {-80, 160}, {-60, 90}, {-90, 40}, {-60, 5}}, 12, new int[]{0, 300, 650}, false));
        // 2. 鈴鹿風の流れるS字と高速コーナー（逆走方向）
        list.add(new TestTracks("esses", new double[][]{
                {0, 0}, {180, -20}, {260, 30}, {300, 110}, {250, 160}, {210, 130}, {170, 170}, {130, 140}, {90, 180},
                {50, 150}, {0, 190}, {-80, 170}, {-120, 100}, {-100, 40}}, 11, new int[]{0, 500}, true));
        // 3. 狭い街中風（直角コーナー続き）、ゲートはスタートだけ
        list.add(new TestTracks("street", new double[][]{
                {0, 0}, {120, 0}, {125, 5}, {125, 80}, {120, 85}, {60, 85}, {55, 90}, {55, 140}, {50, 145}, {-40, 145},
                {-45, 140}, {-45, 5}, {-40, 0}}, 9, new int[]{0}, false));
        return list;
    }
}
