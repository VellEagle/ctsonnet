package com.velleagle.ctsonnet.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 路面から、スタートラインを通る 1 周の道順をいくつも見つける。
 *
 * <ol>
 *   <li>路面を細らせて、道の真ん中の線だけの骨組みにする</li>
 *   <li>骨組みを、分かれ道（点）と、そのあいだの道（枝）に分ける。行き止まりや小さな島は消す</li>
 *   <li>スタートラインから通過方向へ進んで、戻ってくる道順をすべて調べる。
 *       <b>分かれ道で急に折り返す道順（ピットの入口から逆走して入るなど）は捨てる</b></li>
 *   <li>同じような道順をまとめて、サーキットらしい順に並べる</li>
 * </ol>
 */
final class RouteFinder {

    /**
     * 1 周の道順。
     *
     * @param points 道の真ん中の点 {x, z, y}（スタートラインから順に、だいたい 1m おき）
     * @param length 1 周の長さ [m]
     * @param quality 道順の自然さ（0〜1。急な折り返しや、ピットのような狭い道を通るほど小さい）
     */
    record Route(List<double[]> points, double length, double quality) {
        /** おすすめの順（長く回れて、自然なほど上）。 */
        double score() {
            return length * quality;
        }
    }

    /** 埋めてから考える穴の大きさ [ブロック]（駐車中の車・ポール・小さな島）。 */
    private static final int HOLE = 150;
    /** これより狭い道は、道順に入れない [m]。 */
    private static final double MIN_WIDTH = 4.0;
    /** 調べる手数の上限（分かれ道がとても多いとき用）。 */
    private static final int MAX_STEPS = 400_000;
    private static final int MAX_FOUND = 600;
    /** 分かれ道での曲がりがこれより急なら（cos）、その道順は捨てる。 */
    private static final double SHARPEST = -0.75;

    /** これより近ければ、同じ道 [m]。 */
    private static final double NEAR = 12.0;

    /** これより不自然な道順は、候補に出さない。 */
    private static final double MIN_QUALITY = 0.5;

    /** 分かれ道のあいだの道。 */
    private static final class Edge {
        int a;
        int b;
        /** a から b への点の並び。 */
        int[] nodes;
        double length;
        double width;
        /** バンクの内側の、平らな所を通る道か（狭く見えても、本コース）。 */
        boolean banked;
        boolean start;
        boolean gone;

        int other(int v) {
            return v == a ? b : a;
        }
    }

    private final RoadGraph graph;
    private final Gate start;
    private final List<Edge> edges = new ArrayList<>();
    private Edge startEdge;
    private boolean startForward;

    private RouteFinder(RoadGraph graph, Gate start) {
        this.graph = graph;
        this.start = start;
    }

    /** 道順を、おすすめの順に。 */
    static List<Route> find(RoadGraph road, Gate start, List<double[]> through, int limit) {
        RouteFinder finder = new RouteFinder(road.filled(HOLE), start);
        finder.split(finder.thin());
        finder.findStart();
        finder.simplify();
        List<Route> found = finder.walk(through);
        found.sort((p, q) -> Double.compare(q.score(), p.score()));
        List<Route> kept = new ArrayList<>();
        double finest = found.stream().mapToDouble(Route::quality).max().orElse(0);
        for (Route route : found) {
            if (kept.size() >= limit) {
                break;
            }
            // 折り返しや狭い道だらけの道順は、ほかにまともなものがあれば出さない
            if (route.quality() < Math.min(MIN_QUALITY, finest)) {
                continue;
            }
            boolean fresh = true;
            for (Route other : kept) {
                if (same(route, other)) {
                    fresh = false;
                    break;
                }
            }
            if (fresh) {
                kept.add(route);
            }
        }
        return kept;
    }

    // ------------------------------------------------------------------
    // 骨組み
    // ------------------------------------------------------------------

    private static final int[] DX = {0, 1, 1, 1, 0, -1, -1, -1};
    private static final int[] DZ = {-1, -1, 0, 1, 1, 1, 0, -1};

    private int[] around;

    /** 路面を端から 1 枚ずつ削って、つながりを保ったまま太さ 1 の線にする（Zhang–Suen）。 */
    private boolean[] thin() {
        int n = graph.size();
        around = new int[n * 8];
        for (int i = 0; i < n; i++) {
            for (int d = 0; d < 8; d++) {
                around[i * 8 + d] = graph.neighbor(i, DX[d], DZ[d]);
            }
        }
        boolean[] on = new boolean[n];
        Arrays.fill(on, true);
        int[] list = new int[n];
        int size = 0;
        for (int i = 0; i < n; i++) {
            list[size++] = i;
        }
        int[] remove = new int[n];
        int idle = 0;
        for (int pass = 0; idle < 2; pass ^= 1) {
            int removed = 0;
            for (int k = 0; k < size; k++) {
                if (removable(on, list[k], pass)) {
                    remove[removed++] = list[k];
                }
            }
            for (int k = 0; k < removed; k++) {
                on[remove[k]] = false;
            }
            int left = 0;
            for (int k = 0; k < size; k++) {
                if (on[list[k]]) {
                    list[left++] = list[k];
                }
            }
            size = left;
            idle = removed == 0 ? idle + 1 : 0;
        }
        return on;
    }

    private boolean at(boolean[] on, int node, int d) {
        int next = around[node * 8 + d];
        return next >= 0 && on[next];
    }

    private boolean removable(boolean[] on, int node, int pass) {
        int count = 0;
        int turns = 0;
        boolean previous = at(on, node, 7);
        for (int d = 0; d < 8; d++) {
            boolean now = at(on, node, d);
            if (now) {
                count++;
                if (!previous) {
                    turns++;
                }
            }
            previous = now;
        }
        if (count < 2 || count > 6 || turns != 1) {
            return false;
        }
        boolean north = at(on, node, 0);
        boolean east = at(on, node, 2);
        boolean south = at(on, node, 4);
        boolean west = at(on, node, 6);
        return pass == 0 ? !(north && east && south) && !(east && south && west)
                : !(north && east && west) && !(north && south && west);
    }

    /** 骨組みの隣どうし。まっすぐ隣を回っても行ける斜めは数えない。 */
    private int[] links(boolean[] on, int node) {
        int[] out = new int[8];
        int k = 0;
        for (int d = 0; d < 8; d++) {
            if (at(on, node, d) && (d % 2 == 0 || !at(on, node, d - 1) && !at(on, node, (d + 1) % 8))) {
                out[k++] = around[node * 8 + d];
            }
        }
        return Arrays.copyOf(out, k);
    }

    /** 骨組みを枝に分ける。 */
    private void split(boolean[] on) {
        int n = graph.size();
        int[][] links = new int[n][];
        for (int i = 0; i < n; i++) {
            if (on[i]) {
                links[i] = links(on, i);
            }
        }
        BitSet done = new BitSet(n);
        for (int i = 0; i < n; i++) {
            if (on[i] && links[i].length != 2 && links[i].length != 0) {
                done.set(i);
                for (int next : links[i]) {
                    if (!done.get(next) || links[next].length != 2) {
                        // 両端が分かれ道の短い枝は、片方からだけ
                        if (links[next].length != 2 && next < i) {
                            continue;
                        }
                        trace(links, done, i, next);
                    }
                }
            }
        }
        // 分かれ道の無い、ただの輪
        for (int i = 0; i < n; i++) {
            if (on[i] && links[i].length == 2 && !done.get(i)) {
                done.set(i);
                trace(links, done, i, links[i][0]);
            }
        }
    }

    private void trace(int[][] links, BitSet done, int from, int first) {
        List<Integer> path = new ArrayList<>(List.of(from));
        int previous = from;
        int node = first;
        while (node != from && links[node].length == 2) {
            path.add(node);
            done.set(node);
            int next = links[node][0] == previous ? links[node][1] : links[node][0];
            previous = node;
            node = next;
        }
        path.add(node);
        Edge edge = new Edge();
        edge.a = from;
        edge.b = node;
        edge.nodes = path.stream().mapToInt(Integer::intValue).toArray();
        measure(edge);
        edges.add(edge);
    }

    private void measure(Edge edge) {
        double length = 0;
        for (int k = 1; k < edge.nodes.length; k++) {
            length += distance(edge.nodes[k - 1], edge.nodes[k]);
        }
        edge.length = length;
        // 分かれ道のすぐそばは、つながる先の道の広さが混ざるので見ない
        int skip = Math.min(edge.nodes.length / 4, (int) Math.max(graph.edgeDistance(edge.a), graph.edgeDistance(edge.b)));
        double[] widths = new double[edge.nodes.length - 2 * skip];
        for (int k = 0; k < widths.length; k++) {
            widths[k] = graph.edgeDistance(edge.nodes[k + skip]) * 2.0;
        }
        Arrays.sort(widths);
        edge.width = widths[widths.length / 4];
        int banked = 0;
        for (int node : edge.nodes) {
            banked += graph.isBanked(node) ? 1 : 0;
        }
        edge.banked = banked * 5 > edge.nodes.length;
    }

    private double distance(int p, int q) {
        return Math.hypot(graph.x(p) - graph.x(q), graph.z(p) - graph.z(q));
    }

    // ------------------------------------------------------------------
    // 整理
    // ------------------------------------------------------------------

    /** スタートラインが横切っている枝。 */
    private void findStart() {
        double[] along = start.alongDirection();
        double[] forward = start.forward();
        double half = Math.hypot(start.bx() - start.ax(), start.bz() - start.az()) * 0.5 + 3.0;
        double best = Double.MAX_VALUE;
        for (Edge edge : edges) {
            for (int k = 1; k < edge.nodes.length; k++) {
                double p = ahead(edge.nodes[k - 1], forward);
                double q = ahead(edge.nodes[k], forward);
                if (p < 0 == q < 0) {
                    continue;
                }
                int node = edge.nodes[k];
                double side = (graph.x(node) + 0.5 - start.centerX()) * along[0]
                        + (graph.z(node) + 0.5 - start.centerZ()) * along[1];
                if (Math.abs(side) > half || Math.abs(graph.y(node) - start.y()) > 4.0) {
                    continue;
                }
                // 幅の広い道ほど本線らしい
                double cost = Math.abs(side) - graph.edgeDistance(node) * 2.0;
                if (cost < best) {
                    best = cost;
                    startEdge = edge;
                    int i = Math.max(0, k - 10);
                    int j = Math.min(edge.nodes.length - 1, k + 10);
                    startForward = ahead(edge.nodes[j], forward) > ahead(edge.nodes[i], forward);
                }
            }
        }
        if (startEdge == null) {
            throw new RoadGraph.BuildException("ctsonnet.error.gate_not_on_road", 0);
        }
        startEdge.start = true;
    }

    private double ahead(int node, double[] forward) {
        return (graph.x(node) + 0.5 - start.centerX()) * forward[0]
                + (graph.z(node) + 0.5 - start.centerZ()) * forward[1];
    }

    private void simplify() {
        for (Edge edge : edges) {
            edge.gone = !edge.start && edge.width < MIN_WIDTH && edge.length > 6.0;
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            Map<Integer, List<Edge>> at = byVertex();
            for (Edge edge : edges) {
                if (edge.gone || edge.start) {
                    continue;
                }
                boolean loose = edge.a != edge.b && (at.get(edge.a).size() == 1 || at.get(edge.b).size() == 1);
                if (loose || edge.a == edge.b) {
                    edge.gone = true;
                    changed = true;
                }
            }
            if (changed) {
                continue;
            }
            for (var entry : at.entrySet()) {
                List<Edge> here = entry.getValue();
                if (here.size() == 2 && here.get(0) != here.get(1)) {
                    join(entry.getKey(), here.get(0), here.get(1));
                    changed = true;
                    break;
                }
            }
            if (changed) {
                continue;
            }
            // 分かれ道が道幅より近くに 2 つあれば、1 つにまとめる
            for (Edge edge : edges) {
                if (!edge.gone && !edge.start
                        && edge.length < Math.max(graph.edgeDistance(edge.a), graph.edgeDistance(edge.b))) {
                    int keep = graph.edgeDistance(edge.a) >= graph.edgeDistance(edge.b) ? edge.a : edge.b;
                    int drop = edge.other(keep);
                    edge.gone = true;
                    for (Edge e : edges) {
                        if (!e.gone) {
                            e.a = e.a == drop ? keep : e.a;
                            e.b = e.b == drop ? keep : e.b;
                        }
                    }
                    changed = true;
                    break;
                }
            }
            if (changed) {
                continue;
            }
            // 島の両側を通る短い道は、広いほうだけ残す
            for (List<Edge> here : at.values()) {
                for (Edge p : here) {
                    for (Edge q : here) {
                        if (p == q || p.gone || q.gone || p.start || Math.max(p.length, q.length) > 90.0
                                || !(p.a == q.a && p.b == q.b || p.a == q.b && p.b == q.a)
                                || apart(points(p), points(q)) >= 10.0 && apart(points(q), points(p)) >= 10.0) {
                            continue;
                        }
                        if (q.start || p.width < q.width || p.width == q.width && p.length > q.length) {
                            p.gone = true;
                            changed = true;
                        }
                    }
                }
            }
        }
        edges.removeIf(e -> e.gone);
    }

    private List<double[]> points(Edge edge) {
        List<double[]> points = new ArrayList<>();
        for (int node : edge.nodes) {
            points.add(new double[]{graph.x(node), graph.z(node), graph.y(node)});
        }
        return points;
    }

    private Map<Integer, List<Edge>> byVertex() {
        Map<Integer, List<Edge>> at = new HashMap<>();
        for (Edge edge : edges) {
            if (!edge.gone) {
                at.computeIfAbsent(edge.a, k -> new ArrayList<>()).add(edge);
                at.computeIfAbsent(edge.b, k -> new ArrayList<>()).add(edge);
            }
        }
        return at;
    }

    /** 分かれ道ではなくなった点 v で、2 本の枝を 1 本につなぐ。 */
    private void join(int v, Edge p, Edge q) {
        if (q.start) {
            Edge t = p;
            p = q;
            q = t;
        }
        int[] first = p.b == v ? p.nodes : reversed(p.nodes);
        int[] second = q.a == v ? q.nodes : reversed(q.nodes);
        if (p.start && p.b != v) {
            startForward = !startForward;
        }
        int[] nodes = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, nodes, first.length, second.length);
        int a = p.b == v ? p.a : p.b;
        int b = q.a == v ? q.b : q.a;
        p.nodes = nodes;
        p.a = a;
        p.b = b;
        q.gone = true;
        measure(p);
    }

    private static int[] reversed(int[] nodes) {
        int[] out = new int[nodes.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = nodes[nodes.length - 1 - i];
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 1 周を調べる
    // ------------------------------------------------------------------

    private int steps;
    private Map<Integer, List<Edge>> vertices;
    private final List<Edge> stack = new ArrayList<>();
    private final List<Boolean> forwards = new ArrayList<>();
    private final BitSet visited = new BitSet();
    private List<double[]> through;
    private final List<Route> routes = new ArrayList<>();

    private List<Route> walk(List<double[]> passing) {
        vertices = byVertex();
        through = passing;
        int from = startForward ? startEdge.a : startEdge.b;
        int to = startForward ? startEdge.b : startEdge.a;
        stack.add(startEdge);
        forwards.add(startForward);
        if (from == to) {
            finish();
        }
        go(to, from);
        return routes;
    }

    private void go(int v, int goal) {
        if (v == goal) {
            if (stack.size() > 1) {
                finish();
            }
            return;
        }
        visited.set(v);
        for (Edge edge : vertices.getOrDefault(v, List.of())) {
            if (edge.start || edge.a == edge.b || steps++ > MAX_STEPS || routes.size() >= MAX_FOUND) {
                continue;
            }
            int next = edge.other(v);
            if (visited.get(next)) {
                continue;
            }
            Edge last = stack.get(stack.size() - 1);
            if (bend(last, forwards.get(forwards.size() - 1), edge, edge.a == v) < SHARPEST) {
                continue;
            }
            stack.add(edge);
            forwards.add(edge.a == v);
            go(next, goal);
            stack.remove(stack.size() - 1);
            forwards.remove(forwards.size() - 1);
        }
        visited.clear(v);
    }

    /** 枝 p から q へ移るときの向きの変わり方（cos。1 = まっすぐ、-1 = 折り返し）。 */
    private double bend(Edge p, boolean pForward, Edge q, boolean qForward) {
        int[] in = pForward ? p.nodes : reversed(p.nodes);
        int[] out = qForward ? q.nodes : reversed(q.nodes);
        int v = pForward ? p.b : p.a;
        double near = graph.edgeDistance(v);
        int i0 = far(in, in.length - 1, -1, v, near + 14.0);
        int i1 = far(in, in.length - 1, -1, v, near * 0.5);
        int o0 = far(out, 0, 1, v, near * 0.5);
        int o1 = far(out, 0, 1, v, near + 14.0);
        double ax = graph.x(in[i1]) - graph.x(in[i0]);
        double az = graph.z(in[i1]) - graph.z(in[i0]);
        double bx = graph.x(out[o1]) - graph.x(out[o0]);
        double bz = graph.z(out[o1]) - graph.z(out[o0]);
        double len = Math.hypot(ax, az) * Math.hypot(bx, bz);
        return len < 1.0e-6 ? 1.0 : (ax * bx + az * bz) / len;
    }

    private int far(int[] nodes, int from, int dir, int v, double wanted) {
        int k = from;
        while (k + dir >= 0 && k + dir < nodes.length && distance(nodes[k], v) < wanted) {
            k += dir;
        }
        return k;
    }

    private void finish() {
        // 最後の分かれ道（スタートの枝へ戻る所）
        double sharp = 1.0;
        for (int k = 0; k < stack.size(); k++) {
            int next = (k + 1) % stack.size();
            if (stack.size() > 1) {
                sharp = Math.min(sharp, bend(stack.get(k), forwards.get(k), stack.get(next), forwards.get(next)));
            }
        }
        if (sharp < SHARPEST) {
            return;
        }
        List<Integer> nodes = new ArrayList<>();
        double length = 0;
        double odd = 0;
        double[][] widths = new double[stack.size()][];
        for (int k = 0; k < stack.size(); k++) {
            Edge edge = stack.get(k);
            int[] part = forwards.get(k) ? edge.nodes : reversed(edge.nodes);
            for (int node : part) {
                nodes.add(node);
            }
            length += edge.length;
            widths[k] = new double[]{edge.width, edge.length, edge.banked ? 1 : 0};
        }
        // ふだんの道幅（長さで重みをつけた真ん中）に比べて、狭すぎる・広すぎる道をどれだけ通るか
        double[][] sorted = widths.clone();
        Arrays.sort(sorted, (p, q) -> Double.compare(p[0], q[0]));
        double half = 0;
        double usual = 0;
        for (double[] w : sorted) {
            half += w[1];
            if (half >= length * 0.5) {
                usual = w[0];
                break;
            }
        }
        for (double[] w : widths) {
            if (w[2] == 0 && w[0] < usual * 0.6 || w[0] > Math.max(40.0, usual * 3.0)) {
                odd += w[1];
            }
        }
        List<double[]> points = new ArrayList<>();
        int begin = 0;
        double best = Double.MAX_VALUE;
        for (int k = 0; k < stack.get(0).nodes.length; k++) {
            double d = Math.hypot(graph.x(nodes.get(k)) + 0.5 - start.centerX(), graph.z(nodes.get(k)) + 0.5 - start.centerZ());
            if (d < best) {
                best = d;
                begin = k;
            }
        }
        for (int k = 0; k < nodes.size(); k++) {
            int node = nodes.get((begin + k) % nodes.size());
            points.add(new double[]{graph.x(node) + 0.5, graph.z(node) + 0.5, graph.y(node)});
        }
        for (double[] wanted : through) {
            boolean passes = false;
            for (int node : nodes) {
                double d = Math.hypot(graph.x(node) + 0.5 - wanted[0], graph.z(node) + 0.5 - wanted[1]);
                if (d <= graph.edgeDistance(node) + 3.0) {
                    passes = true;
                    break;
                }
            }
            if (!passes) {
                return;
            }
        }
        double quality = Math.max(0.05, 1.0 - 0.8 * Math.min(1.0, odd / length * 2.0) + Math.min(0.0, sharp) * 0.7);
        routes.add(new Route(points, length, quality));
    }

    /** ほとんど同じ所を通る道順か（離れている所が、あわせてこの長さより短い [m]）。 */
    private static final double SAME = 30.0;

    private static boolean same(Route p, Route q) {
        return Math.abs(p.length() - q.length()) < 0.06 * Math.max(p.length(), q.length())
                && apart(p.points(), q.points()) < SAME && apart(q.points(), p.points()) < SAME;
    }

    /** p のうち、q から離れている長さ [m]。 */
    private static double apart(List<double[]> p, List<double[]> q) {
        double far = 0;
        for (int i = 0; i < p.size(); i += 5) {
            double[] a = p.get(i);
            boolean near = false;
            for (int j = 0; j < q.size() && !near; j += 3) {
                double[] b = q.get(j);
                double dx = a[0] - b[0];
                double dz = a[1] - b[1];
                near = dx * dx + dz * dz < NEAR * NEAR && Math.abs(a[2] - b[2]) < 3.0;
            }
            if (!near) {
                far += 5;
            }
        }
        return far;
    }
}
