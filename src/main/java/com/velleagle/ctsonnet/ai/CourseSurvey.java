package com.velleagle.ctsonnet.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * スタートラインから路面を読んで、選べる道順（ルート）と、そこに置くチェックポイントを用意する。
 *
 * <p>路面を読むところまで（{@link RoadKinds#survey}）だけがワールドに触る。ここから先は読み取った路面だけを
 * 使うので、<b>サーバーの処理を止めずに、別のスレッドで動かせる</b>。</p>
 */
public final class CourseSurvey {

    /** 選べるルート 1 つ。{@code gates} は自動で決めた数のチェックポイント（先頭はスタートライン）。 */
    public record Candidate(Track track, List<Gate> gates, double quality) {
    }

    /**
     * 上から見た路面の図。
     *
     * @param cell 1 マスの大きさ [ブロック]
     * @param road 路面のあるマス（{@code x + z * width} 番目の印）
     */
    public record RoadMap(int x, int z, int width, int height, int cell, byte[] road) {
        public boolean at(int cx, int cz) {
            if (cx < 0 || cz < 0 || cx >= width || cz >= height) {
                return false;
            }
            int i = cx + cz * width;
            return (road[i >> 3] >> (i & 7) & 1) != 0;
        }
    }

    /** 自動で決めるチェックポイントの間隔の目安 [m]。 */
    private static final double SPACING = 150.0;
    public static final int MIN_COUNT = 3;
    /** Kuruma の上限は 32。 */
    public static final int MAX_COUNT = 31;
    /** 自動で決めるときの上限。 */
    private static final int AUTO_COUNT = 24;
    /** 路面の端から外へ、ゲートを伸ばす長さ [m]（端の白線や縁石を踏んで曲がっても数えられるように）。 */
    private static final double OVERHANG = 2.0;
    /** 図のマスの数の上限。 */
    private static final int MAX_CELLS = 1_600_000;

    /** 読み取った路面（あとのほうほど、路面とみなす種類を減らしたもの）。 */
    private final List<RoadGraph> graphs;
    private final Gate start;
    private RoadGraph graph;

    CourseSurvey(List<RoadGraph> graphs, Gate start) {
        this.graphs = graphs;
        this.start = start;
        this.graph = graphs.get(graphs.size() - 1);
    }

    /**
     * 選べるルート。おすすめの順。
     *
     * @param through 必ず通ってほしい所 {x, z}
     */
    public List<Candidate> candidates(List<double[]> through, int limit) {
        for (int g = graphs.size() - 1; g >= 0; g--) {
            graph = graphs.get(g);
            List<Candidate> found = new ArrayList<>();
            for (RouteFinder.Route route : RouteFinder.find(graph, start, through, limit)) {
                Candidate candidate = candidate(route);
                if (candidate != null && found.stream().noneMatch(c -> sameTrack(c.track(), candidate.track()))) {
                    found.add(candidate);
                }
            }
            preferRoomy(found);
            if (!found.isEmpty()) {
                return found;
            }
        }
        return List.of();
    }

    /** 長さがほとんど同じなら（途中のシケインを通るかどうかなど）、いちばん狭い所が広いほうを先にする。 */
    private static void preferRoomy(List<Candidate> found) {
        for (int i = 1; i < found.size(); i++) {
            for (int k = i; k > 0; k--) {
                Candidate p = found.get(k - 1);
                Candidate q = found.get(k);
                if (Math.abs(p.track().length() - q.track().length()) > 0.03 * p.track().length()
                        || Math.abs(p.quality() - q.quality()) > 0.1 || narrowest(q.track()) <= narrowest(p.track())) {
                    break;
                }
                found.set(k - 1, q);
                found.set(k, p);
            }
        }
    }

    private static double narrowest(Track track) {
        double least = Double.MAX_VALUE;
        for (int i = 0; i < track.size(); i++) {
            least = Math.min(least, track.widthLeft[i] + track.widthRight[i]);
        }
        return least;
    }

    private static boolean sameTrack(Track p, Track q) {
        return Math.abs(p.length() - q.length()) < 0.02 * p.length() && strays(p, q).isEmpty();
    }

    /** 道順を、実際に走れるコースにする。できなければ null。 */
    private Candidate candidate(RouteFinder.Route route) {
        for (double spacing : new double[]{120.0, 70.0, 200.0}) {
            List<Integer> at = guides(route, spacing);
            for (int tries = 0; tries < 6; tries++) {
                List<Gate> gates = new ArrayList<>(List.of(start));
                for (int i : at) {
                    gates.add(guide(route, i));
                }
                Track track;
                try {
                    // まず線を気にせずに（速い）道順だけ合わせる
                    track = TrackBuilder.trace(graph, gates);
                    if (strays(route, track).isEmpty()) {
                        track = TrackBuilder.buildCourse(gates, graph).track();
                    }
                } catch (RoadGraph.BuildException e) {
                    break;
                }
                List<Integer> stray = strays(route, track);
                if (stray.isEmpty()) {
                    List<Gate> placed = checkpoints(track, 0);
                    return placed == null ? null : new Candidate(track, placed, route.quality());
                }
                // 別の道へそれた所に、道しるべを足す
                for (int i : stray) {
                    if (!at.contains(i)) {
                        at.add(i);
                    }
                }
                at.sort(null);
                if (at.size() > 60) {
                    break;
                }
            }
        }
        return null;
    }

    /** 道しるべのゲートを置く番号。なるべく、分かれ道から離れた、ふつうの道幅の所。 */
    private List<Integer> guides(RouteFinder.Route route, double spacing) {
        List<double[]> points = route.points();
        int n = points.size();
        double[] edge = new double[n];
        for (int i = 0; i < n; i++) {
            edge[i] = edge(points.get(i));
        }
        double[] sorted = edge.clone();
        Arrays.sort(sorted);
        double usual = sorted[n / 2];
        int count = (int) Math.max(3, Math.round(route.length() / spacing) - 1);
        double step = (double) n / (count + 1);
        List<Integer> at = new ArrayList<>();
        for (int k = 1; k <= count; k++) {
            int middle = (int) Math.round(k * step);
            int slack = (int) (step * 0.35);
            int best = middle;
            double bestCost = Double.MAX_VALUE;
            for (int i = middle - slack; i <= middle + slack; i++) {
                double[] a = direction(points, i - 10, i);
                double[] b = direction(points, i, i + 10);
                double bend = 1.0 - (a[0] * b[0] + a[1] * b[1]);
                double cost = bend * 10.0 + Math.abs(edge[Math.floorMod(i, n)] - usual) * 0.4
                        + Math.abs(i - middle) / (double) Math.max(1, slack);
                if (cost < bestCost) {
                    bestCost = cost;
                    best = i;
                }
            }
            at.add(Math.floorMod(best, n));
        }
        at.sort(null);
        return at;
    }

    private double edge(double[] point) {
        int node = graph.findAt(point[0], point[1], point[2], RoadGraph.STEP_TOLERANCE);
        return node < 0 ? 2.0 : graph.edgeDistance(node);
    }

    private static double[] direction(List<double[]> points, int from, int to) {
        double[] a = points.get(Math.floorMod(from, points.size()));
        double[] b = points.get(Math.floorMod(to, points.size()));
        double dx = b[0] - a[0];
        double dz = b[1] - a[1];
        double len = Math.max(1.0e-6, Math.hypot(dx, dz));
        return new double[]{dx / len, dz / len};
    }

    private Gate guide(RouteFinder.Route route, int i) {
        double[] p = route.points().get(i);
        double[] f = direction(route.points(), i - 8, i + 8);
        double half = Math.max(3.0, edge(p));
        return new Gate(p[0] - f[1] * half, p[1] + f[0] * half, p[0] + f[1] * half, p[1] - f[0] * half, p[2], f[0], f[1]);
    }

    /** 道順のうち、できたコースが通っていない区間の、真ん中の番号。 */
    private List<Integer> strays(RouteFinder.Route route, Track track) {
        List<double[]> points = route.points();
        int n = points.size();
        boolean[] far = new boolean[n];
        for (int i = 0; i < n; i += 3) {
            double[] p = points.get(i);
            boolean off = distance(track, p[0], p[1], p[2]) > edge(p) + 6.0;
            for (int k = i; k < Math.min(n, i + 3); k++) {
                far[k] = off;
            }
        }
        List<Integer> middles = middles(far);
        if (middles.isEmpty() && track.length() > route.length() * 1.15) {
            // 道順には無い所まで回っている（ふつうは起きない）
            middles.add(n / 2);
        }
        return middles;
    }

    /** track の中心線のうち、other が通っていない区間の、真ん中の番号。 */
    private static List<Integer> strays(Track track, Track other) {
        int n = track.size();
        boolean[] far = new boolean[n];
        for (int i = 0; i < n; i += 3) {
            boolean off = distance(other, track.x[i], track.z[i], track.y[i])
                    > Math.max(4.0, (track.widthLeft[i] + track.widthRight[i]) * 0.5);
            for (int k = i; k < Math.min(n, i + 3); k++) {
                far[k] = off;
            }
        }
        return middles(far);
    }

    private static List<Integer> middles(boolean[] far) {
        List<Integer> middles = new ArrayList<>();
        int begin = -1;
        for (int i = 0; i <= far.length; i++) {
            boolean now = i < far.length && far[i];
            if (now && begin < 0) {
                begin = i;
            } else if (!now && begin >= 0) {
                if (i - begin >= 6) {
                    middles.add((begin + i) / 2);
                }
                begin = -1;
            }
        }
        return middles;
    }

    private static double distance(Track track, double x, double z, double y) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i < track.size(); i += 2) {
            if (Math.abs(track.y[i] - y) > 4.0) {
                continue;
            }
            double dx = track.x[i] - x;
            double dz = track.z[i] - z;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return Math.sqrt(best);
    }

    // ------------------------------------------------------------------
    // チェックポイント
    // ------------------------------------------------------------------

    /**
     * コースに count 個のチェックポイントを置く（0 なら長さに合わせて決める）。先頭はスタートライン。
     * <b>置いた線だけから、同じ道順をもう一度作れることを確かめる。</b>別の道へそれるなら、そこに 1 個ずつ足すので、
     * count より多くなることがある。どうしても同じ道順にならなければ null。
     */
    public List<Gate> checkpoints(Track track, int count) {
        int n = track.size();
        int wanted = count > 0 ? Math.max(MIN_COUNT, Math.min(MAX_COUNT, count))
                : (int) Math.max(MIN_COUNT, Math.min(AUTO_COUNT, Math.round(track.length() / SPACING) - 1));
        for (; wanted <= MAX_COUNT; wanted += Math.max(2, wanted / 4)) {
            List<Integer> at = spread(track, wanted);
            for (int tries = 0; tries < 6 && at.size() <= MAX_COUNT; tries++) {
                List<Gate> gates = new ArrayList<>(List.of(start));
                for (int i : at) {
                    gates.add(gateAt(track, i));
                }
                List<Integer> stray;
                try {
                    Track again = TrackBuilder.buildCourse(gates, graph).track();
                    stray = strays(track, again);
                    if (stray.isEmpty() && again.length() < track.length() * 1.05) {
                        return gates;
                    }
                } catch (RoadGraph.BuildException e) {
                    break;
                }
                int before = at.size();
                for (int i : stray) {
                    if (at.stream().noneMatch(a -> Math.abs(a - i) < 8)) {
                        at.add(i);
                    }
                }
                at.sort(null);
                if (at.size() == before) {
                    break;
                }
            }
        }
        return null;
    }

    /** rebuilt が track と同じ道順か（置く前の、最後の確かめ）。 */
    public static boolean follows(Track track, Track rebuilt) {
        return strays(track, rebuilt).isEmpty() && rebuilt.length() < track.length() * 1.05;
    }

    /** 1 周にほぼ等間隔で、なるべくまっすぐな所。 */
    private static List<Integer> spread(Track track, int count) {
        int n = track.size();
        double step = (double) n / (count + 1);
        int slack = (int) (step * 0.3);
        List<Integer> at = new ArrayList<>();
        for (int k = 1; k <= count; k++) {
            int middle = (int) Math.round(k * step);
            int best = middle;
            double bestCost = Double.MAX_VALUE;
            for (int i = middle - slack; i <= middle + slack; i++) {
                // まっすぐで、道幅がふつうの所ほどよい。等間隔から離れるほど少し嫌う
                double bend = 1.0 - straight(track, i - 12, i + 12);
                int w = Math.floorMod(i, n);
                double wide = track.widthLeft[w] + track.widthRight[w];
                double cost = bend * 10.0 + wide * 0.03 + Math.abs(i - middle) / (double) Math.max(1, slack) * 0.3;
                if (cost < bestCost) {
                    bestCost = cost;
                    best = i;
                }
            }
            at.add(Math.max(1, Math.min(n - 1, best)));
        }
        at.sort(null);
        return at;
    }

    /** 2 点での進む向きの近さ（1 = 同じ向き）。 */
    private static double straight(Track track, int a, int b) {
        int i = Math.floorMod(a, track.size());
        int j = Math.floorMod(b, track.size());
        return track.rightX[i] * track.rightX[j] + track.rightZ[i] * track.rightZ[j];
    }

    private static Gate gateAt(Track track, int i) {
        double right = track.widthRight[i] + OVERHANG;
        double left = track.widthLeft[i] + OVERHANG;
        return new Gate(track.x[i] + track.rightX[i] * right, track.z[i] + track.rightZ[i] * right,
                track.x[i] - track.rightX[i] * left, track.z[i] - track.rightZ[i] * left, track.y[i],
                track.rightZ[i], -track.rightX[i]);
    }

    // ------------------------------------------------------------------
    // 図
    // ------------------------------------------------------------------

    /** ルートの広がりに合わせた、路面の図。 */
    public RoadMap map(List<Candidate> candidates) {
        double minX = Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (Candidate candidate : candidates) {
            Track track = candidate.track();
            for (int i = 0; i < track.size(); i++) {
                minX = Math.min(minX, track.x[i]);
                maxX = Math.max(maxX, track.x[i]);
                minZ = Math.min(minZ, track.z[i]);
                maxZ = Math.max(maxZ, track.z[i]);
            }
        }
        int x = (int) Math.floor(minX) - 40;
        int z = (int) Math.floor(minZ) - 40;
        int w = (int) Math.ceil(maxX) + 40 - x;
        int h = (int) Math.ceil(maxZ) + 40 - z;
        int cell = 1;
        while ((long) (w / cell + 1) * (h / cell + 1) > MAX_CELLS) {
            cell++;
        }
        int cw = w / cell + 1;
        int ch = h / cell + 1;
        byte[] road = new byte[(cw * ch + 7) / 8];
        for (int node = 0; node < graph.size(); node++) {
            int cx = Math.floorDiv(graph.x(node) - x, cell);
            int cz = Math.floorDiv(graph.z(node) - z, cell);
            if (cx >= 0 && cz >= 0 && cx < cw && cz < ch) {
                int i = cx + cz * cw;
                road[i >> 3] |= (byte) (1 << (i & 7));
            }
        }
        return new RoadMap(x, z, cw, ch, cell, road);
    }
}
