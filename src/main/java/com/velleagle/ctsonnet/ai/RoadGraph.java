package com.velleagle.ctsonnet.ai;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 路面のブロックをつないだ網。
 *
 * <p>1 ブロック（1m 四方）を 1 つの点として、ゲートの下の路面から塗りつぶしで広げる。
 * 同じ (x, z) に高さ違いの点を複数持てるので、立体交差の上下は別の点になる。</p>
 */
public final class RoadGraph {

    /** 同じ所の路面とみなす高さの差 [m]（立体交差の上下を見分ける）。 */
    public static final double STEP_TOLERANCE = 1.6;
    /**
     * 車が越えられる段差 [m]。ハーフブロックの段まで。Kuruma の車は 1 ブロックの段を登れず、壁と同じように
     * ぶつかって止まる（階段状に積んだバンクなど）。
     */
    static final double LOW_STEP = 0.6;
    /** {@link #LOW_STEP} では 1 周つながらないコースのときだけ使う、大きいほうの段差 [m]。 */
    static final double HIGH_STEP = STEP_TOLERANCE;

    /** この網で、隣とつながっているとみなした段差 [m]。 */
    private double step = HIGH_STEP;

    double step() {
        return step;
    }

    private int[] xs = new int[1024];
    private int[] zs = new int[1024];
    private float[] ys = new float[1024];
    /** 路面のブロックではなく、路面にはさまれた白線・塗装などを埋めた点か。 */
    private boolean[] paint = new boolean[1024];
    private int count;
    private final Map<Long, int[]> columns = new HashMap<>();

    /** 各点から路面の端までの距離 [m]。{@link #computeEdgeDistance} の後で使える。 */
    private float[] edgeDistance;
    /** 各点から、車がぶつかる高さの壁までの距離 [m]。{@link #WALL_REACH} より遠ければ無限大。 */
    private float[] wallDistance;
    /** 路面と同じブロックを階段状に積んだ、バンクのすぐそばか。 */
    private boolean[] banked;

    /** 8 方向の隣（{@code node * 9 + (dx + 1) * 3 + dz + 1} 番目。いなければ -1）。塗り広げ終わってから作る。 */
    private int[] links;
    /** {@link #without} で作った網の、元の網と、元の点の番号からこの網の番号への表（取り除いた点は -1）。 */
    private RoadGraph base;
    private int[] remap;

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    public int size() {
        return count;
    }

    public int x(int node) {
        return xs[node];
    }

    public int z(int node) {
        return zs[node];
    }

    public float y(int node) {
        return ys[node];
    }

    /** 路面にはさまれた白線・塗装などを埋めた点か。 */
    public boolean isPaint(int node) {
        return paint[node];
    }

    public float edgeDistance(int node) {
        return edgeDistance[node];
    }

    /** 車がぶつかる高さの壁（縁石の先のガードなど）までの距離 [m]。近くに無ければ無限大。 */
    public float wallDistance(int node) {
        return wallDistance[node];
    }

    /** 階段状に積んだバンクのすぐそばか。 */
    boolean isBanked(int node) {
        return banked != null && node < banked.length && banked[node];
    }

    /** 壁までの距離を調べる範囲 [ブロック]。 */
    private static final int WALL_REACH = 5;
    /** 路面よりこれだけ高ければ、乗り越えられない壁とみなす [m]。 */
    private static final double WALL_HEIGHT = 0.6;

    /** 路面のすぐ外（2 ブロックまで）にある壁を探して、まわりの点に距離を付ける。 */
    private void findWalls(RoadProbe probe) {
        wallDistance = new float[count];
        banked = new boolean[count];
        Arrays.fill(wallDistance, Float.POSITIVE_INFINITY);
        Set<Long> seen = new HashSet<>();
        for (int node = 0; node < count; node++) {
            if (edgeDistance[node] > 0.6F) {
                continue;
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    int wx = xs[node] + dx;
                    int wz = zs[node] + dz;
                    if (find(wx, wz, ys[node], STEP_TOLERANCE) >= 0 || seen.contains(key(wx, wz))) {
                        continue;
                    }
                    double top = probe.topY(wx, wz, ys[node]);
                    if (Double.isNaN(top) || top - ys[node] <= WALL_HEIGHT) {
                        continue;
                    }
                    seen.add(key(wx, wz));
                    boolean bank = !Double.isNaN(probe.surfaceY(wx, wz, ys[node]));
                    for (int ex = -WALL_REACH; ex <= WALL_REACH; ex++) {
                        for (int ez = -WALL_REACH; ez <= WALL_REACH; ez++) {
                            int near = find(wx + ex, wz + ez, ys[node], STEP_TOLERANCE);
                            if (near >= 0) {
                                // 点の真ん中から、壁のブロックの面まで
                                float d = (float) Math.hypot(Math.max(0.0, Math.abs(ex) - 0.5),
                                        Math.max(0.0, Math.abs(ez) - 0.5));
                                wallDistance[near] = Math.min(wallDistance[near], d);
                                banked[near] |= bank;
                            }
                        }
                    }
                }
            }
        }
    }

    /** (x, z) の列で、高さ nearY から tolerance 以内にある点。無ければ -1。 */
    public int find(int x, int z, double nearY, double tolerance) {
        if (base != null) {
            int node = base.find(x, z, nearY, tolerance);
            return node < 0 ? -1 : remap[node];
        }
        int[] list = columns.get(key(x, z));
        if (list == null) {
            return -1;
        }
        int best = -1;
        double bestDy = tolerance;
        for (int i = 1; i <= list[0]; i++) {
            int node = list[i];
            double dy = Math.abs(ys[node] - nearY);
            if (dy <= bestDy) {
                bestDy = dy;
                best = node;
            }
        }
        return best;
    }

    /** ワールド座標 (x, z) の点に一番近い路面の点。 */
    public int findAt(double x, double z, double nearY, double tolerance) {
        return find((int) Math.floor(x), (int) Math.floor(z), nearY, tolerance);
    }

    private int add(int x, int z, float y) {
        if (count == xs.length) {
            int n = xs.length * 2;
            xs = Arrays.copyOf(xs, n);
            zs = Arrays.copyOf(zs, n);
            ys = Arrays.copyOf(ys, n);
            paint = Arrays.copyOf(paint, n);
        }
        int id = count++;
        xs[id] = x;
        zs[id] = z;
        ys[id] = y;
        long k = key(x, z);
        int[] list = columns.get(k);
        if (list == null) {
            list = new int[]{1, id};
        } else {
            if (list[0] + 1 >= list.length) {
                list = Arrays.copyOf(list, list.length * 2);
            }
            list[++list[0]] = id;
        }
        columns.put(k, list);
        return id;
    }

    /** 失敗の理由。 */
    public static final class BuildException extends RuntimeException {
        public final String key;
        public final Object[] args;

        public BuildException(String key, Object... args) {
            super(key);
            this.key = key;
            this.args = args;
        }
    }

    /**
     * 種の点から路面を塗り広げる。
     *
     * @param seeds    {x, z, y} の並び
     * @param minX     調べる範囲
     * @param maxNodes 点の数の上限。超えたら {@link BuildException}
     * @param maxGap   路面にはさまれた白線や塗装を、この幅まで路面として埋める [ブロック]
     * @param step     隣とつながっているとみなす段差 [m]
     */
    public static RoadGraph flood(RoadProbe probe, List<double[]> seeds,
                                  int minX, int minZ, int maxX, int maxZ, int maxNodes, int maxGap,
                                  double step) {
        RoadGraph graph = new RoadGraph();
        graph.step = step;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (double[] seed : seeds) {
            int x = (int) Math.floor(seed[0]);
            int z = (int) Math.floor(seed[1]);
            double y = probe.surfaceY(x, z, seed[2]);
            if (Double.isNaN(y) || graph.find(x, z, y, 0.5) >= 0) {
                continue;
            }
            queue.add(graph.add(x, z, (float) y));
        }
        if (graph.count == 0) {
            throw new BuildException("ctsonnet.error.no_road_at_gate");
        }
        int bridged = 0;
        while (true) {
            graph.spread(probe, queue, minX, minZ, maxX, maxZ, maxNodes);
            // 広がりきったら、白線や塗装の向こう側へ橋をかけて、また広げる
            int end = graph.count;
            for (int node = bridged; node < end; node++) {
                graph.bridge(probe, queue, node, minX, minZ, maxX, maxZ, maxNodes, maxGap);
            }
            bridged = end;
            if (queue.isEmpty() && graph.count == end) {
                break;
            }
        }
        graph.closeHoles(probe, maxNodes);
        graph.computeEdgeDistance();
        graph.findWalls(probe);
        return graph;
    }

    /** これより小さい塗り残しは埋める [ブロック]。 */
    private static final int HOLE = 40;

    /**
     * まわりを全部路面に囲まれた、小さな塗装の塗り残しを埋める。線が斜めに交わる所や、太い文字の真ん中は、
     * 8 方向のどれにも近くに路面が無くて {@link #bridge} では埋まらない。
     */
    private void closeHoles(RoadProbe probe, int maxNodes) {
        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};
        Set<Long> seen = new HashSet<>();
        int end = count;
        for (int node = 0; node < end; node++) {
            for (int d = 0; d < 4; d++) {
                int hx = xs[node] + dx[d];
                int hz = zs[node] + dz[d];
                if (find(hx, hz, ys[node], STEP_TOLERANCE) >= 0 || !seen.add(((long) hx << 32) ^ (hz & 0xffffffffL))) {
                    continue;
                }
                double top = probe.paintY(hx, hz, ys[node]);
                if (Double.isNaN(top) || Math.abs(top - ys[node]) > PAINT_STEP) {
                    continue;
                }
                List<double[]> hole = new ArrayList<>();
                hole.add(new double[]{hx, hz, top});
                Set<Long> inHole = new HashSet<>(Set.of(((long) hx << 32) ^ (hz & 0xffffffffL)));
                boolean closed = true;
                for (int k = 0; k < hole.size() && closed; k++) {
                    double[] cell = hole.get(k);
                    for (int e = 0; e < 4 && closed; e++) {
                        int x = (int) cell[0] + dx[e];
                        int z = (int) cell[1] + dz[e];
                        if (find(x, z, (float) cell[2], STEP_TOLERANCE) >= 0 || !inHole.add(((long) x << 32) ^ (z & 0xffffffffL))) {
                            continue;
                        }
                        double y = probe.paintY(x, z, cell[2]);
                        if (Double.isNaN(y) || Math.abs(y - cell[2]) > PAINT_STEP || hole.size() >= HOLE) {
                            closed = false;
                        } else {
                            hole.add(new double[]{x, z, y});
                        }
                    }
                }
                seen.addAll(inHole);
                if (closed) {
                    for (double[] cell : hole) {
                        int id = addLimited((int) cell[0], (int) cell[1], (float) cell[2], maxNodes);
                        paint[id] = true;
                    }
                }
            }
        }
    }

    /** 路面のブロックを 4 方向に塗り広げる。 */
    private void spread(RoadProbe probe, ArrayDeque<Integer> queue, int minX, int minZ, int maxX, int maxZ, int maxNodes) {
        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};
        while (!queue.isEmpty()) {
            int node = queue.poll();
            int x = xs[node];
            int z = zs[node];
            float y = ys[node];
            for (int d = 0; d < 4; d++) {
                int nx = x + dx[d];
                int nz = z + dz[d];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) {
                    continue;
                }
                if (find(nx, nz, y, STEP_TOLERANCE) >= 0) {
                    continue;
                }
                double ny = probe.surfaceY(nx, nz, y);
                if (Double.isNaN(ny) || Math.abs(ny - y) > step) {
                    continue;
                }
                queue.add(addLimited(nx, nz, (float) ny, maxNodes));
            }
        }
    }

    private int addLimited(int x, int z, float y, int maxNodes) {
        if (count >= maxNodes) {
            throw new BuildException("ctsonnet.error.road_too_large", maxNodes);
        }
        return add(x, z, y);
    }

    /** 白線や塗装の上面は、路面とこれより段差があれば壁や縁石とみなして埋めない [m]。 */
    private static final double PAINT_STEP = 0.55;

    /**
     * 路面の点から 8 方向へ、白線・塗装の上を maxGap ブロックまでたどる。向こう側がまた路面なら、間を埋めてつなぐ。
     * 向こう側が芝生や壁なら何もしない（コースの端の白線は、路面に含めない）。
     */
    private void bridge(RoadProbe probe, ArrayDeque<Integer> queue, int node,
                        int minX, int minZ, int maxX, int maxZ, int maxNodes, int maxGap) {
        if (paint[node]) {
            return;
        }
        float[] tops = new float[maxGap + 1];
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                double y = ys[node];
                for (int k = 1; k <= maxGap + 1; k++) {
                    int x = xs[node] + dx * k;
                    int z = zs[node] + dz * k;
                    if (x < minX || x > maxX || z < minZ || z > maxZ) {
                        break;
                    }
                    int there = find(x, z, y, STEP_TOLERANCE);
                    double road = there >= 0 ? ys[there] : probe.surfaceY(x, z, y);
                    if (!Double.isNaN(road) && (there < 0 || !paint[there])) {
                        if (k > 1 && Math.abs(road - y) <= PAINT_STEP) {
                            for (int j = 1; j < k; j++) {
                                int px = xs[node] + dx * j;
                                int pz = zs[node] + dz * j;
                                if (find(px, pz, tops[j], STEP_TOLERANCE) < 0) {
                                    int id = addLimited(px, pz, tops[j], maxNodes);
                                    paint[id] = true;
                                }
                            }
                            if (there < 0) {
                                queue.add(addLimited(x, z, (float) road, maxNodes));
                            }
                        }
                        break;
                    }
                    double top = there >= 0 ? ys[there] : probe.paintY(x, z, y);
                    if (k > maxGap || Double.isNaN(top) || Math.abs(top - y) > PAINT_STEP) {
                        break;
                    }
                    tops[k] = (float) top;
                    y = top;
                }
            }
        }
    }

    /** 指定した点を取り除いた網。 */
    public RoadGraph without(boolean[] removed) {
        RoadGraph graph = new RoadGraph();
        graph.base = this;
        graph.step = step;
        graph.remap = new int[count];
        int left = 0;
        for (int i = 0; i < count; i++) {
            graph.remap[i] = removed[i] ? -1 : left++;
        }
        graph.count = left;
        graph.xs = new int[left];
        graph.zs = new int[left];
        graph.ys = new float[left];
        graph.paint = new boolean[left];
        graph.links = new int[left * 9];
        graph.wallDistance = new float[left];
        graph.banked = new boolean[left];
        for (int i = 0; i < count; i++) {
            int id = graph.remap[i];
            if (id < 0) {
                continue;
            }
            graph.xs[id] = xs[i];
            graph.zs[id] = zs[i];
            graph.ys[id] = ys[i];
            graph.paint[id] = paint[i];
            graph.wallDistance[id] = wallDistance[i];
            graph.banked[id] = banked[i];
            for (int d = 0; d < 9; d++) {
                int next = links[i * 9 + d];
                graph.links[id * 9 + d] = next < 0 ? -1 : graph.remap[next];
            }
        }
        graph.computeEdgeDistance();
        return graph;
    }

    private void link() {
        links = new int[count * 9];
        for (int i = 0; i < count; i++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    links[i * 9 + (dx + 1) * 3 + dz + 1] = find(xs[i] + dx, zs[i] + dz, ys[i], step + 0.01);
                }
            }
        }
    }

    /** 路面に囲まれた max ブロックまでの穴（止まっている車・ポール・小さな島など）を、路面として埋めた網。 */
    RoadGraph filled(int max) {
        RoadGraph graph = new RoadGraph();
        graph.step = step;
        for (int i = 0; i < count; i++) {
            int id = graph.add(xs[i], zs[i], ys[i]);
            graph.paint[id] = paint[i];
        }
        graph.banked = banked;
        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};
        Set<Long> seen = new HashSet<>();
        for (int node = 0; node < count; node++) {
            for (int d = 0; d < 4; d++) {
                int hx = xs[node] + dx[d];
                int hz = zs[node] + dz[d];
                float y = ys[node];
                if (find(hx, hz, y, STEP_TOLERANCE) >= 0 || !seen.add(key(hx, hz))) {
                    continue;
                }
                List<int[]> hole = new ArrayList<>(List.of(new int[]{hx, hz}));
                Set<Long> inHole = new HashSet<>(Set.of(key(hx, hz)));
                for (int k = 0; k < hole.size() && hole.size() <= max; k++) {
                    for (int e = 0; e < 4; e++) {
                        int x = hole.get(k)[0] + dx[e];
                        int z = hole.get(k)[1] + dz[e];
                        if (find(x, z, y, STEP_TOLERANCE) < 0 && inHole.add(key(x, z))) {
                            hole.add(new int[]{x, z});
                        }
                    }
                }
                seen.addAll(inHole);
                if (hole.size() <= max) {
                    for (int[] cell : hole) {
                        graph.add(cell[0], cell[1], y);
                    }
                }
            }
        }
        graph.computeEdgeDistance();
        return graph;
    }

    /** 8 方向の隣。存在しなければ -1。 */
    public int neighbor(int node, int dx, int dz) {
        return links[node * 9 + (dx + 1) * 3 + dz + 1];
    }

    /** 端からの距離を、端の点から 8 方向に広げて求める。 */
    private void computeEdgeDistance() {
        if (links == null) {
            link();
        }
        edgeDistance = new float[count];
        Arrays.fill(edgeDistance, Float.MAX_VALUE);
        IntHeap heap = new IntHeap(count);
        float[] key = edgeDistance;
        for (int i = 0; i < count; i++) {
            boolean edge = neighbor(i, 1, 0) < 0 || neighbor(i, -1, 0) < 0
                    || neighbor(i, 0, 1) < 0 || neighbor(i, 0, -1) < 0;
            if (edge) {
                key[i] = 0.5F;
                heap.push(i, key[i]);
            }
        }
        while (!heap.isEmpty()) {
            float d = heap.topKey();
            int node = heap.pop();
            if (d > key[node]) {
                continue;
            }
            for (int ddx = -1; ddx <= 1; ddx++) {
                for (int ddz = -1; ddz <= 1; ddz++) {
                    if (ddx == 0 && ddz == 0) {
                        continue;
                    }
                    int n = neighbor(node, ddx, ddz);
                    if (n < 0) {
                        continue;
                    }
                    float nd = d + ((ddx != 0 && ddz != 0) ? 1.4142F : 1.0F);
                    if (nd < key[n]) {
                        key[n] = nd;
                        heap.push(n, nd);
                    }
                }
            }
        }
    }

    /** 点の番号を優先度つきで出し入れする最小ヒープ。 */
    static final class IntHeap {
        private int[] nodes;
        private float[] keys;
        private int size;

        IntHeap(int capacity) {
            nodes = new int[Math.max(16, capacity)];
            keys = new float[nodes.length];
        }

        boolean isEmpty() {
            return size == 0;
        }

        float topKey() {
            return keys[0];
        }

        void push(int node, float key) {
            if (size == nodes.length) {
                nodes = Arrays.copyOf(nodes, size * 2);
                keys = Arrays.copyOf(keys, size * 2);
            }
            int i = size++;
            while (i > 0) {
                int parent = (i - 1) >>> 1;
                if (keys[parent] <= key) {
                    break;
                }
                nodes[i] = nodes[parent];
                keys[i] = keys[parent];
                i = parent;
            }
            nodes[i] = node;
            keys[i] = key;
        }

        int pop() {
            int top = nodes[0];
            int lastNode = nodes[--size];
            float lastKey = keys[size];
            int i = 0;
            while (true) {
                int child = 2 * i + 1;
                if (child >= size) {
                    break;
                }
                if (child + 1 < size && keys[child + 1] < keys[child]) {
                    child++;
                }
                if (keys[child] >= lastKey) {
                    break;
                }
                nodes[i] = nodes[child];
                keys[i] = keys[child];
                i = child;
            }
            nodes[i] = lastNode;
            keys[i] = lastKey;
            return top;
        }
    }
}
