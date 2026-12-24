import com.velleagle.ctsonnet.ai.*;
import java.util.*;

/**
 * 路面に線が描かれたコースでも、道と 1 周の長さを正しく読めるかのテスト（ワールドのデータは使わない）。
 * 使い方: java RoadKindsTest
 */
public class RoadKindsTest {
    static final double[][] CTRL = {{0, 0}, {120, -10}, {230, 0}, {270, 60}, {220, 110}, {150, 90}, {90, 130}, {10, 120}, {-40, 60}};

    /** 中心線からの横の位置 side と、スタートからの距離 along で、塗装のブロックを決める。無ければ null。 */
    interface Paint { String at(double side, double along, double half); }

    static int failed;

    /** 架空のコースと、そのブロック。 */
    record World(TestTracks track, double[] s, BlockReader<String> blocks) {
    }

    static World world(String name, double width, Paint paint, boolean checkpoints) {
        TestTracks t = new TestTracks(name, CTRL, width, checkpoints ? new int[]{0, 250, 500, 750} : new int[]{0}, false);
        int n = t.cx.length;
        double[] s = new double[n + 1];
        for (int i = 0; i < n; i++) s[i + 1] = s[i] + Math.hypot(t.cx[(i + 1) % n] - t.cx[i], t.cz[(i + 1) % n] - t.cz[i]);
        Map<Long, String> cache = new HashMap<>();
        BlockReader<String> blocks = (x, z, from, to) -> {
            if (from < 63 || to > 63) return null;
            String kind = cache.computeIfAbsent(((long) x << 32) ^ (z & 0xffffffffL), k -> {
                double px = x + 0.5, pz = z + 0.5, best = 1e18, side = 0, along = 0;
                for (int i = 0; i < n; i++) {
                    int j = (i + 1) % n;
                    double dx = t.cx[j] - t.cx[i], dz = t.cz[j] - t.cz[i], l = Math.hypot(dx, dz);
                    double u = Math.max(0, Math.min(1, ((px - t.cx[i]) * dx + (pz - t.cz[i]) * dz) / (l * l)));
                    double ex = px - t.cx[i] - dx * u, ez = pz - t.cz[i] - dz * u, d = ex * ex + ez * ez;
                    if (d < best) { best = d; along = s[i] + l * u; side = (ex * -dz + ez * dx) / l; }
                }
                if (Math.abs(side) > width / 2) return "grass";
                String p = paint.at(side, along, width / 2);
                return p == null ? "asphalt" : p;
            });
            return new BlockReader.Cell<>(kind, 64, kind.equals("grass"));
        };
        return new World(t, s, blocks);
    }

    static void check(String name, double width, Paint paint, boolean checkpoints) {
        World world = world(name, width, paint, checkpoints);
        TestTracks t = world.track();
        double[] s = world.s();
        BlockReader<String> blocks = world.blocks();
        int n = t.cx.length;
        for (boolean auto : new boolean[]{false, true}) {
            String result;
            boolean ok;
            try {
                RoadKinds<String> kinds = new RoadKinds<>(blocks, t.gates);
                CourseSurvey.Candidate best = null;
                for (int k2 = 0; auto && best == null && k2 < RoadKinds.ATTEMPTS; k2++) {
                    List<CourseSurvey.Candidate> all = kinds.survey(320, 800000, k -> k, k2).candidates(List.of(), 4);
                    best = all.isEmpty() ? null : all.get(0);
                }
                RoadKinds.Built<String> b = auto ? new RoadKinds<>(blocks, best.gates()).build(320, 800000, k -> k) : kinds.build(320, 800000, k -> k);
                Track track = b.track();
                double[] w = new double[track.size()];
                for (int i = 0; i < w.length; i++) w[i] = track.widthLeft[i] + track.widthRight[i];
                Arrays.sort(w);
                double median = w[w.length / 2];
                // 端の白線（片側 1.5m）は道に数えない
                double road = width - (paint.at(width / 2 - 0.5, 1, width / 2) != null && paint.at(width / 2 - 0.5, 30, width / 2) != null ? 3 : 0);
                ok = Math.abs(track.length() - s[n]) < s[n] * 0.03 && median > road * 0.8 && w[0] > road * 0.5 && track.grid.isEmpty();
                if (auto) ok &= b.gates().size() >= 4 && CourseSurvey.follows(best.track(), track);
                result = String.format("length %.0f (%.0f) width min %.1f median %.1f gates %d grid %d %s", track.length(), s[n], w[0], median, b.gates().size(), track.grid.size(), b.road());
            } catch (RoadGraph.BuildException e) {
                ok = false;
                result = e.key + Arrays.toString(e.args);
            }
            if (!ok) failed++;
            System.out.printf("%s %-22s %-5s %s%n", ok ? "ok  " : "FAIL", name, auto ? "auto" : "line", result);
        }
    }

    /**
     * スタートの枠。lanes の横の位置に、first から step おきに count 個ずつ（列ごとに shift ずらして）描き、
     * 見つかった枠の数と位置が合っているかを見る。extra は枠ではない塗装。
     */
    static void grid(String name, double[] lanes, double first, double step, double shift, int count, boolean legs, Paint extra) {
        World w = world(name, 16, (x, d, h) -> {
            double back = LAP[0] - d;
            for (int l = 0; l < lanes.length; l++) for (int k = 0; k < count; k++) {
                double b = back - (first + k * step + l * shift), side = Math.abs(x - lanes[l]);
                if (b >= 0 && b < 1.2 && side < 2 || legs && b >= 0 && b < 3 && side < 2 && side > 1) return "white";
            }
            return extra.at(x, d, h);
        }, false);
        CourseSurvey.Candidate c = null;
        for (int k = 0; c == null && k < RoadKinds.ATTEMPTS; k++) {
            List<CourseSurvey.Candidate> all = new RoadKinds<>(w.blocks(), w.track().gates).survey(320, 800000, q -> q, k).candidates(List.of(), 2);
            c = all.isEmpty() ? null : all.get(0);
        }
        Track track = new RoadKinds<>(w.blocks(), c.gates()).build(320, 800000, q -> q).track();
        int wrong = 0;
        for (double[] g : track.grid) {
            double back = Math.floorMod(-(int) g[0], track.size()) - 3.0;
            boolean near = false;
            for (int l = 0; l < lanes.length; l++) for (int k = 0; k < count; k++)
                near |= Math.abs(back - (first + k * step + l * shift)) < 2.5 && Math.abs(g[1] - lanes[l]) < 2.0;
            if (!near) wrong++;
        }
        int want = lanes.length * count;
        boolean ok = wrong == 0 && track.grid.size() == want;
        if (!ok) failed++;
        if (!ok) for (double[] g : track.grid) System.out.printf("   back %d side %.1f%n", Math.floorMod(-(int) g[0], track.size()) - 3, g[1]);
        System.out.printf("%s grid %-18s found %d of %d, wrong %d%n", ok ? "ok  " : "FAIL", name, track.grid.size(), want, wrong);
    }

    static final double[] LAP = new double[1];

    public static void main(String[] a) {
        World plain = world("plain", 16, (x, d, h) -> null, false);
        LAP[0] = plain.s()[plain.s().length - 1];
        Paint none = (x, d, h) -> null;
        Paint noise = (x, d, h) -> d < 3 && ((int) Math.floor(x) + (int) Math.floor(d) & 1) == 0 ? "white"   // 市松模様
                : d > 20 && d < 26 && x > 4 && x < 7 ? "white"                                             // 前方の短い線
                : LAP[0] - d > 60 && LAP[0] - d < 64 && Math.abs(x) < 1.5 ? "white" : null;                  // 後ろの矢印
        for (boolean legs : new boolean[]{false, true}) for (Paint extra : List.of(none, noise)) {
            String tag = (legs ? "box " : "bar ") + (extra == noise ? "noise " : "");
            grid(tag + "stagger", new double[]{-3.5, 3.5}, 4, 10, 5, 5, legs, extra);
            grid(tag + "pairs", new double[]{-3.5, 3.5}, 4, 9, 0, 6, legs, extra);
            grid(tag + "three", new double[]{-5, 0, 5}, 5, 12, 4, 4, legs, extra == noise ? (x, d, h) -> d < 26 ? noise.at(x, d, h) : null : extra);
            grid(tag + "single", new double[]{3}, 6, 8, 0, 6, legs, extra);
        }
        for (double width : new double[]{10, 14, 20}) {
            for (boolean cp : new boolean[]{false, true}) {
                String tag = (int) width + (cp ? "m+cp " : "m ");
                check(tag + "plain", width, (x, d, h) -> null, cp);
                for (int k : new int[]{1, 2, 3, 6}) check(tag + "cross" + k, width, (x, d, h) -> d % 120 > 60 && d % 120 < 60 + k ? "white" : null, cp);
                check(tag + "start", width, (x, d, h) -> d < 2 ? (((int) Math.floor(x) & 1) == 0 ? "white" : "black") : null, cp);
                check(tag + "edges", width, (x, d, h) -> Math.abs(x) > h - 1.5 ? "white" : null, cp);
                check(tag + "center", width, (x, d, h) -> Math.abs(x) < 0.7 ? "white" : null, cp);
                check(tag + "dashes", width, (x, d, h) -> Math.abs(x) < 0.7 && d % 9 < 5 ? "white" : null, cp);
                check(tag + "dashes2", width, (x, d, h) -> Math.abs(x) < 1.2 && d % 12 < 6 ? "white" : null, cp);
                check(tag + "all", width, (x, d, h) -> Math.abs(x) > h - 1.5 || Math.abs(x) < 0.7 && d % 200 < 150 ? "white" : d % 100 > 50 && d % 100 < 53 ? "yellow" : null, cp);
                check(tag + "letters", width, (x, d, h) -> d % 90 > 40 && d % 90 < 52 && Math.abs(x) < h * 0.6 && ((int) (d / 2) + (int) Math.floor(x / 2) & 1) == 0 ? "white" : null, cp);
            }
        }
        System.out.println(failed == 0 ? "all ok" : failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
