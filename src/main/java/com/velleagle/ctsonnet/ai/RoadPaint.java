package com.velleagle.ctsonnet.ai;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/**
 * 路面に描かれた線の見分け。
 *
 * <ul>
 *   <li><b>道に沿って長く続く細い線</b> … コースの端の白線や、ピットレーンとの境。越えてはいけない</li>
 *   <li><b>短いもの・道を横切るもの</b> … スタートライン・スタートの枠・矢印・破線。上を走ってよい</li>
 * </ul>
 */
final class RoadPaint {

    /** 線の太さがこれ以下なら「道に沿った細い線」 [m]。 */
    private static final double LINE_WIDTH = 3.2;
    /** 道に沿ってこれより長く続いていたら、コースの端の線とみなす [m]。 */
    private static final int EDGE_LENGTH = 30;
    /** 真ん中の線が 1 周のこの割合より長く続いていたら、センターラインとみなす。 */
    private static final double CENTER_LINE_SHARE = 0.4;

    private final RoadGraph graph;
    private final Track track;
    /** 各点に一番近い中心線の番号。 */
    private final int[] nearest;
    private final boolean[] edge;
    private boolean anyEdge;

    RoadPaint(RoadGraph graph, Track track) {
        this.graph = graph;
        this.track = track;
        this.nearest = nearestIndices();
        this.edge = findEdgeLines();
    }

    boolean hasEdgeLines() {
        return anyEdge;
    }

    /** コースの端の線にあたる点。 */
    boolean[] edgeLines() {
        return edge;
    }

    /** 中心線から路面の上を広げて、各点に一番近い中心線の番号を付ける。 */
    private int[] nearestIndices() {
        int[] near = new int[graph.size()];
        Arrays.fill(near, -1);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int i = 0; i < track.size(); i++) {
            int node = graph.findAt(track.x[i], track.z[i], track.y[i], RoadGraph.STEP_TOLERANCE);
            if (node >= 0 && near[node] < 0) {
                near[node] = i;
                queue.add(node);
            }
        }
        while (!queue.isEmpty()) {
            int node = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int next = dx == 0 && dz == 0 ? -1 : graph.neighbor(node, dx, dz);
                    if (next >= 0 && near[next] < 0) {
                        near[next] = refine(next, near[node]);
                        queue.add(next);
                    }
                }
            }
        }
        return near;
    }

    /** 隣の点の番号から始めて、いちばん近い番号へ寄せる。 */
    private int refine(int node, int start) {
        int n = track.size();
        int best = start;
        double bestD = distance2(node, start);
        for (int dir = -1; dir <= 1; dir += 2) {
            for (int i = Math.floorMod(start + dir, n); ; i = Math.floorMod(i + dir, n)) {
                double d = distance2(node, i);
                if (d >= bestD) {
                    break;
                }
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private double distance2(int node, int i) {
        double dx = graph.x(node) + 0.5 - track.x[i];
        double dz = graph.z(node) + 0.5 - track.z[i];
        return dx * dx + dz * dz;
    }

    /** (dirX, dirZ) の向きに、塗装が続く長さ [m]（両側あわせて。limit で打ち切り）。 */
    private double run(int node, double dirX, double dirZ, double limit) {
        double x = graph.x(node) + 0.5;
        double z = graph.z(node) + 0.5;
        double total = 1.0;
        for (int side = -1; side <= 1; side += 2) {
            for (double t = 0.5; t <= limit; t += 0.5) {
                int there = graph.findAt(x + dirX * t * side, z + dirZ * t * side,
                        graph.y(node), RoadGraph.STEP_TOLERANCE);
                if (there == node) {
                    continue;
                }
                if (there < 0 || !graph.isPaint(there)) {
                    break;
                }
                total += 0.5;
            }
        }
        return total;
    }

    /** 道に沿った細い線の一部か（道を横切る線ではなく）。 */
    private boolean isAlong(int node) {
        int i = nearest[node];
        double across = run(node, track.rightX[i], track.rightZ[i], LINE_WIDTH + 1);
        return across <= LINE_WIDTH && run(node, track.rightZ[i], -track.rightX[i], LINE_WIDTH + 1) >= across;
    }

    private boolean[] findEdgeLines() {
        int size = graph.size();
        boolean[] along = new boolean[size];
        for (int node = 0; node < size; node++) {
            along[node] = graph.isPaint(node) && nearest[node] >= 0 && isAlong(node);
        }
        List<List<Integer>> lines = new ArrayList<>();
        List<List<Integer>> middles = new ArrayList<>();
        BitSet divided = new BitSet();
        for (List<Integer> part : components(along, 3)) {
            BitSet covered = new BitSet();
            for (int node : part) {
                covered.set(nearest[node]);
            }
            if (covered.cardinality() < EDGE_LENGTH) {
                continue;
            }
            if (isMiddle(part)) {
                middles.add(part);
                divided.or(covered);
            } else {
                lines.add(part);
            }
        }
        // 道の真ん中の線が 1 周の多くに続いていれば、公道のようなセンターライン。上を走ってよい。
        // 一部だけなら、ピットレーンや分かれ道との境
        if (divided.cardinality() < track.size() * CENTER_LINE_SHARE) {
            lines.addAll(middles);
        }
        boolean[] found = new boolean[size];
        for (List<Integer> part : lines) {
            anyEdge = true;
            for (int node : part) {
                found[node] = true;
            }
        }
        return found;
    }

    /** 道の真ん中あたりに続いている線か。 */
    private boolean isMiddle(List<Integer> part) {
        int middle = 0;
        for (int node : part) {
            int i = nearest[node];
            double side = (graph.x(node) + 0.5 - track.x[i]) * track.rightX[i]
                    + (graph.z(node) + 0.5 - track.z[i]) * track.rightZ[i];
            double center = (track.widthRight[i] - track.widthLeft[i]) * 0.5;
            if (Math.abs(side - center) <= (track.widthRight[i] + track.widthLeft[i]) * 0.2) {
                middle++;
            }
        }
        return middle >= part.size() * 0.6;
    }

    /**
     * 印の付いた点を、となりどうしでまとめる。道に沿った向きには reach ブロックまで離れていてもよい（破線の切れ目）。
     * 横には離れていない点だけをまとめる（端の白線と、そのそばに描かれた枠を分けるため）。
     */
    private List<List<Integer>> components(boolean[] marked, int reach) {
        List<List<Integer>> parts = new ArrayList<>();
        boolean[] seen = new boolean[marked.length];
        for (int start = 0; start < marked.length; start++) {
            if (!marked[start] || seen[start]) {
                continue;
            }
            List<Integer> part = new ArrayList<>();
            ArrayDeque<Integer> queue = new ArrayDeque<>(List.of(start));
            seen[start] = true;
            while (!queue.isEmpty()) {
                int node = queue.poll();
                part.add(node);
                for (int dx = -reach; dx <= reach; dx++) {
                    for (int dz = -reach; dz <= reach; dz++) {
                        int next = graph.find(graph.x(node) + dx, graph.z(node) + dz, graph.y(node),
                                RoadGraph.STEP_TOLERANCE);
                        if (next >= 0 && marked[next] && !seen[next] && touching(node, dx, dz)) {
                            seen[next] = true;
                            queue.add(next);
                        }
                    }
                }
            }
            parts.add(part);
        }
        return parts;
    }

    private boolean touching(int node, int dx, int dz) {
        if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
            return true;
        }
        int i = nearest[node];
        return Math.abs(dx * track.rightX[i] + dz * track.rightZ[i]) <= 1.2;
    }

    // ------------------------------------------------------------------
    // スタートの枠
    // ------------------------------------------------------------------

    /** 枠の前の線から、車の中心までの距離 [m]。 */
    private static final double CAR_BEHIND_BAR = 3.0;
    /** スタートラインから後ろへ、枠を探す距離 [m]。 */
    private static final int GRID_REACH = 400;

    /** これより多く並んでいれば、スタートの枠とみなす。 */
    private static final int MIN_BOXES = 4;
    /** 横の位置がこれより離れていたら、別の列 [m]。 */
    private static final double SLOPPY = 2.0;

    /** 枠 1 つ。スタートラインから前の線までの距離・横の位置・前の線の幅。 */
    private record Box(double back, double side, double width) {
    }

    /**
     * スタートラインの後ろに描かれた枠（コの字・横棒）を探す。
     *
     * @param course できあがったコース。番号 0 がスタートライン
     */
    List<double[]> grid(Track course) {
        boolean[] marks = new boolean[graph.size()];
        for (int node = 0; node < marks.length; node++) {
            marks[node] = graph.isPaint(node) && !edge[node] && nearest[node] >= 0;
        }
        int n = course.size();
        int reach = Math.min(GRID_REACH, n / 2);
        List<Box> boxes = new ArrayList<>();
        for (List<Integer> part : components(marks, 1)) {
            Box box = box(course, part, reach);
            if (box != null) {
                boxes.add(box);
            }
        }
        boxes = line(boxes);
        List<double[]> grid = new ArrayList<>();
        for (Box box : boxes) {
            int back = (int) Math.round((box.back() + CAR_BEHIND_BAR) / course.spacing);
            grid.add(new double[]{Math.floorMod(-back, n), box.side()});
        }
        return grid;
    }

    /** ひとかたまりの塗装が枠の形なら、その前の線の {スタートラインからの距離, 横の位置}。違えば null。 */
    private Box box(Track course, List<Integer> part, int reach) {
        if (part.size() < 3 || part.size() > 60) {
            return null;
        }
        int n = course.size();
        double[] back = new double[part.size()];
        double[] side = new double[part.size()];
        for (int k = 0; k < back.length; k++) {
            double x = graph.x(part.get(k)) + 0.5;
            double z = graph.z(part.get(k)) + 0.5;
            double best = Double.MAX_VALUE;
            for (int b = 1; b <= reach; b++) {
                int i = Math.floorMod(-b, n);
                double dx = x - course.x[i];
                double dz = z - course.z[i];
                double d = dx * dx + dz * dz;
                if (d < best) {
                    best = d;
                    back[k] = b * course.spacing;
                    side[k] = dx * course.rightX[i] + dz * course.rightZ[i];
                }
            }
            // スタートラインより前にある塗装（市松模様・ピットの出口の線など）は枠ではない。
            // どんなに前にあっても「いちばん近いのはラインのすぐ後ろ」になるので、ここで外す
            if (back[k] <= course.spacing && (x - course.x[0]) * course.rightZ[0] - (z - course.z[0]) * course.rightX[0] > 0) {
                return null;
            }
        }
        double front = Arrays.stream(back).min().orElse(0);
        double length = Arrays.stream(back).max().orElse(0) - front + 1;
        if (front >= reach - 2 || length > 10) {
            return null;
        }
        // 前の線の左右の端
        double lo = Double.MAX_VALUE;
        double hi = -Double.MAX_VALUE;
        for (int k = 0; k < back.length; k++) {
            if (back[k] <= front + 1.0) {
                lo = Math.min(lo, side[k]);
                hi = Math.max(hi, side[k]);
            }
        }
        double width = hi - lo + 1;
        double middle = (lo + hi) * 0.5;
        int at = Math.floorMod(-(int) Math.round(front / course.spacing), n);
        if (middle > course.roadRight[at] - 0.5 || -middle > course.roadLeft[at] - 0.5) {
            return null; // コースの外（ピットの枠など）
        }
        if (Arrays.stream(side).max().orElse(0) - Arrays.stream(side).min().orElse(0) + 1 > width + 1.5) {
            return null; // 前の線からはみ出して広がっている形は、枠ではない
        }
        if (length > width && part.size() > width * length * 0.65) {
            return null; // 中まで塗られた縦長の形は、枠ではなく車線の破線
        }
        return width < 2 || width > 6.5 ? null : new Box(front, middle, width);
    }

    /**
     * 縦の列にそろって、同じ間隔で並んでいるものだけを残す（文字・矢印・ほかの線を枠と間違えないように）。
     * 列の途中で 1〜2 個だけ抜けている所（線と重なって枠に見えなかったもの）は、間隔から補う。
     *
     * @return 前から順。枠らしい並びが無ければ空
     */
    private static List<Box> line(List<Box> found) {
        if (found.size() < MIN_BOXES) {
            return List.of();
        }
        double usual = median(found.stream().mapToDouble(Box::width).toArray());
        List<Box> sorted = new ArrayList<>(found);
        sorted.removeIf(box -> Math.abs(box.width() - usual) > 1.5);
        sorted.sort(Comparator.comparingDouble(Box::side));
        List<List<Box>> lanes = new ArrayList<>();
        for (Box box : sorted) {
            List<Box> lane = lanes.isEmpty() ? null : lanes.get(lanes.size() - 1);
            if (lane == null || box.side() - lane.get(lane.size() - 1).side() > SLOPPY) {
                lanes.add(new ArrayList<>(List.of(box)));
            } else {
                lane.add(box);
            }
        }
        List<Double> gaps = new ArrayList<>();
        for (List<Box> lane : lanes) {
            lane.sort(Comparator.comparingDouble(Box::back));
            for (int i = 1; i < lane.size(); i++) {
                gaps.add(lane.get(i).back() - lane.get(i - 1).back());
            }
        }
        if (gaps.isEmpty()) {
            return List.of();
        }
        double step = median(gaps.stream().mapToDouble(Double::doubleValue).toArray());
        if (step < 5.0 || step > 40.0) {
            return List.of();
        }
        List<Box> kept = new ArrayList<>();
        int real = 0;
        double front = lanes.stream().filter(lane -> lane.size() > 1).mapToDouble(lane -> lane.get(0).back()).min().orElse(0);
        for (List<Box> lane : lanes) {
            boolean started = false;
            for (int i = 0; i < lane.size(); i++) {
                Box box = lane.get(i);
                boolean after = i > 0 && steps(box.back() - lane.get(i - 1).back(), step) > 0;
                int next = i + 1 < lane.size() ? steps(lane.get(i + 1).back() - box.back(), step) : 0;
                if (!after && next == 0) {
                    continue; // 前にも後ろにも、間隔の合う枠が無い
                }
                if (!started) {
                    // この列だけ先頭が見つかっていないとき（スタートラインの模様とくっついているなど）
                    for (double back = box.back() - step; back >= front - 0.5 && back >= 1.0; back -= step) {
                        kept.add(new Box(back, box.side(), usual));
                    }
                }
                started = true;
                kept.add(box);
                real++;
                for (int k = 1; k < next; k++) {
                    double t = (double) k / next;
                    Box other = lane.get(i + 1);
                    kept.add(new Box(box.back() + (other.back() - box.back()) * t,
                            box.side() + (other.side() - box.side()) * t, usual));
                }
            }
        }
        if (kept.stream().allMatch(box -> Math.abs(box.side()) < 1.5)) {
            return List.of(); // 真ん中に 1 列だけなら、センターラインの破線
        }
        kept.sort(Comparator.comparingDouble(Box::back));
        return real < MIN_BOXES || kept.get(0).back() > 80.0 ? List.of() : kept;
    }

    /** gap が間隔 step の何個ぶんか（1〜3）。合わなければ 0。 */
    private static int steps(double gap, double step) {
        for (int k = 1; k <= 3; k++) {
            if (Math.abs(gap - step * k) <= 1.3) {
                return k;
            }
        }
        return 0;
    }

    private static double median(double[] values) {
        Arrays.sort(values);
        return values[values.length / 2];
    }
}
