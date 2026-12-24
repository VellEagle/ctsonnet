package com.velleagle.ctsonnet.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * コースのライン（ゲート）と路面ブロックから、コースの中心線と道幅を作る。
 *
 * <ol>
 *   <li>ゲートの下の路面から、同じ種類のブロックを塗り広げて路面の網を作る（{@link RoadGraph}）。
 *       路面にはさまれた白線や塗装は、いったん全部埋める</li>
 *   <li>ゲートからゲートまで、路面の真ん中を好む経路を探してつなぐ</li>
 *   <li>なめらかにして 1m 間隔に打ち直し、各点で左右の道幅を測る</li>
 *   <li>道に沿って長く続く線（コースの端の白線・ピットとの境）を見つけたら、そこを壁とみなして作り直す
 *       （{@link RoadPaint}）。横切る線・スタートの枠・矢印は埋めたままにする</li>
 * </ol>
 */
public final class TrackBuilder {

    /** 経路探索で端を嫌う強さ。大きいほど真ん中を通る。 */
    private static final double CENTER_PREFERENCE = 6.0;
    /** ゲートの前後どれだけ離れた点から経路を探すか [m]。 */
    private static final double GATE_CLEARANCE = 2.5;
    /** 路面にはさまれた白線・塗装を埋める幅 [ブロック]。ふつうの白線はここまでで足りる。 */
    static final int LINE_GAP = 4;
    /** 道がつながらないときに試す幅（橋の継ぎ目や、色を変えて敷いた区間）。 */
    private static final int[] WIDER_GAPS = {12, 30};
    /** 端の白線を壁とみなしたときに、残っていてほしい道幅 [m]。これより狭くなるなら、道の真ん中の線だったとみなす。 */
    private static final double MIN_ROAD = 7.0;
    /** 道幅として測る最大 [m]。 */
    private static final double MAX_HALF_WIDTH = 40.0;

    private TrackBuilder() {
    }

    /**
     * @param gates      先頭がスタートライン、残りが順番どおりのチェックポイント
     * @param scanRadius ゲートからどれだけ離れた範囲まで路面を探すか [ブロック]
     * @param maxNodes   路面の点の数の上限
     */
    public static Track build(List<Gate> gates, RoadProbe probe, int scanRadius, int maxNodes) {
        return buildCourse(gates, probe, scanRadius, maxNodes).track();
    }

    /** できたコースと、その元になった路面の網。 */
    record Course(Track track, RoadGraph graph) {
    }

    /** ゲートが少なくて、コースの広がりがまだ分からないときに探す範囲 [ブロック]。 */
    private static final int FAR_RADIUS = 1500;

    static Course buildCourse(List<Gate> gates, RoadProbe probe, int scanRadius, int maxNodes) {
        if (gates.size() < 4 && scanRadius < FAR_RADIUS) {
            try {
                return buildWithin(gates, probe, FAR_RADIUS, maxNodes);
            } catch (RoadGraph.BuildException e) {
                if (!"ctsonnet.error.road_too_large".equals(e.key)) {
                    throw e;
                }
            }
        }
        return buildWithin(gates, probe, scanRadius, maxNodes);
    }

    private static Course buildWithin(List<Gate> gates, RoadProbe probe, int scanRadius, int maxNodes) {
        RoadGraph.BuildException first = null;
        for (Reading reading : READINGS) {
            try {
                return buildCourse(gates, flood(gates, probe, scanRadius, maxNodes, reading));
            } catch (RoadGraph.BuildException e) {
                if (first == null && !isDisconnected(e)) {
                    throw e;
                }
                first = first == null ? e : first;
                // 次の読み方を試す
            }
        }
        throw first;
    }

    private static boolean isDisconnected(RoadGraph.BuildException e) {
        return e.key.equals("ctsonnet.error.no_route") || e.key.equals("ctsonnet.error.gate_not_on_road");
    }

    /**
     * 路面の読み方。
     *
     * @param gap  白線や塗装を、路面として埋めてつなぐ幅 [ブロック]
     * @param step 隣とつながっているとみなす段差 [m]
     */
    record Reading(int gap, double step) {
    }

    /** 前から順に試す。1 ブロックの段を越えるのは、ほかの読み方では 1 周できないときだけ。 */
    static final Reading[] READINGS = {
            new Reading(LINE_GAP, RoadGraph.LOW_STEP),
            new Reading(LINE_GAP, RoadGraph.HIGH_STEP),
            new Reading(WIDER_GAPS[0], RoadGraph.LOW_STEP),
            new Reading(WIDER_GAPS[0], RoadGraph.HIGH_STEP),
            new Reading(WIDER_GAPS[1], RoadGraph.HIGH_STEP)};

    /** スタートラインから続いている路面を、できるだけ遠くまで読む。 */
    static RoadGraph survey(Gate start, RoadProbe probe, int scanRadius, int maxNodes, Reading reading) {
        if (scanRadius < FAR_RADIUS) {
            try {
                return flood(List.of(start), probe, FAR_RADIUS, maxNodes, reading);
            } catch (RoadGraph.BuildException e) {
                if (!"ctsonnet.error.road_too_large".equals(e.key)) {
                    throw e;
                }
            }
        }
        return flood(List.of(start), probe, scanRadius, maxNodes, reading);
    }

    /** 読み取ってある路面の上に、ゲートを順に通るコースを作る。 */
    static Course buildCourse(List<Gate> gates, RoadGraph graph) {
        Track open = trace(graph, gates);
        RoadPaint paint = new RoadPaint(graph, open);
        Course course = new Course(open, graph);
        if (paint.hasEdgeLines()) {
            boolean[] walls = paint.edgeLines().clone();
            for (int pass = 0; pass < 3; pass++) {
                RoadGraph inside = graph.without(walls);
                Track track;
                try {
                    track = trace(inside, gates);
                } catch (RoadGraph.BuildException ignored) {
                    // 線を越えないと 1 周できない。線は無視して、道いっぱいを使う
                    break;
                }
                double usual = medianWidth(track);
                if (usual < MIN_ROAD) {
                    break;
                }
                course = new Course(track, inside);
                // 合流や分かれ道では、別のルートの端の線が道を横切っている。
                // そのすき間を無理に通っている所では、まわりの線を無いものとしてやり直す
                if (!openPinches(graph, track, walls, usual * PINCH)) {
                    break;
                }
            }
        }
        course.track().grid = paint.grid(course.track());
        return course;
    }

    /** ふだんの道幅のこの割合より狭くなっていたら、線のすき間を通っているとみなす。 */
    private static final double PINCH = 0.4;
    /** そこから、線を消す距離 [m]。 */
    private static final double PINCH_REACH = 25.0;

    /** 極端に狭い所のまわりの線を、壁から外す。1 つでも外したら true。 */
    private static boolean openPinches(RoadGraph graph, Track track, boolean[] walls, double narrow) {
        List<Integer> pinches = new ArrayList<>();
        for (int i = 0; i < track.size(); i++) {
            if (track.widthLeft[i] + track.widthRight[i] < narrow) {
                pinches.add(i);
            }
        }
        if (pinches.isEmpty()) {
            return false;
        }
        boolean opened = false;
        for (int node = 0; node < walls.length; node++) {
            if (!walls[node]) {
                continue;
            }
            for (int i : pinches) {
                double dx = graph.x(node) + 0.5 - track.x[i];
                double dz = graph.z(node) + 0.5 - track.z[i];
                if (dx * dx + dz * dz < PINCH_REACH * PINCH_REACH && Math.abs(graph.y(node) - track.y[i]) < 3.0) {
                    walls[node] = false;
                    opened = true;
                    break;
                }
            }
        }
        return opened;
    }

    private static double medianWidth(Track track) {
        double[] width = new double[track.size()];
        for (int i = 0; i < width.length; i++) {
            width[i] = track.widthLeft[i] + track.widthRight[i];
        }
        Arrays.sort(width);
        return width[width.length / 2];
    }

    private static RoadGraph flood(List<Gate> gates, RoadProbe probe, int scanRadius, int maxNodes, Reading reading) {
        if (gates.isEmpty()) {
            throw new RoadGraph.BuildException("ctsonnet.error.no_gates");
        }
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        List<double[]> seeds = new ArrayList<>();
        for (Gate gate : gates) {
            minX = Math.min(minX, (int) Math.floor(Math.min(gate.ax(), gate.bx())));
            maxX = Math.max(maxX, (int) Math.ceil(Math.max(gate.ax(), gate.bx())));
            minZ = Math.min(minZ, (int) Math.floor(Math.min(gate.az(), gate.bz())));
            maxZ = Math.max(maxZ, (int) Math.ceil(Math.max(gate.az(), gate.bz())));
            double len = Math.hypot(gate.bx() - gate.ax(), gate.bz() - gate.az());
            int steps = Math.max(1, (int) Math.ceil(len / 0.5));
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                seeds.add(new double[]{gate.ax() + (gate.bx() - gate.ax()) * t,
                        gate.az() + (gate.bz() - gate.az()) * t, gate.y()});
            }
        }
        return RoadGraph.flood(probe, seeds, minX - scanRadius, minZ - scanRadius,
                maxX + scanRadius, maxZ + scanRadius, maxNodes, reading.gap(), reading.step());
    }

    /** 路面の網の上で、ゲートを順につないで 1 周の中心線と道幅を作る。 */
    static Track trace(RoadGraph graph, List<Gate> gates) {
        int n = gates.size();
        double[][] mids = new double[n][];
        boolean[] blocked = new boolean[graph.size()];
        for (int i = 0; i < n; i++) {
            mids[i] = roadCrossing(graph, gates.get(i), i);
        }
        for (int i = 0; i < n; i++) {
            mids[i] = throughLane(graph, gates, mids, i);
        }
        for (int i = 0; i < n; i++) {
            blockGate(graph, blocked, gates.get(i), mids[i]);
        }

        List<double[]> polyline = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Gate from = gates.get(i);
            Gate to = gates.get((i + 1) % n);
            double[] mFrom = mids[i];
            double[] mTo = mids[(i + 1) % n];
            double[] fFrom = from.forward();
            double[] fTo = to.forward();
            int src = nodeNear(graph, mFrom[0] + fFrom[0] * GATE_CLEARANCE, mFrom[1] + fFrom[1] * GATE_CLEARANCE, mFrom[2]);
            int dst = nodeNear(graph, mTo[0] - fTo[0] * GATE_CLEARANCE, mTo[1] - fTo[1] * GATE_CLEARANCE, mTo[2]);
            if (src < 0 || dst < 0) {
                throw new RoadGraph.BuildException("ctsonnet.error.gate_not_on_road", (src < 0 ? i : (i + 1) % n));
            }
            int[] path = findPath(graph, blocked, src, dst);
            if (path == null) {
                throw new RoadGraph.BuildException("ctsonnet.error.no_route", i, (i + 1) % n);
            }
            polyline.add(new double[]{mFrom[0], mFrom[1], mFrom[2]});
            for (int node : path) {
                polyline.add(new double[]{graph.x(node) + 0.5, graph.z(node) + 0.5, graph.y(node)});
            }
        }

        // なめらかにしてから 1m 間隔に打ち直す
        double spacing = 1.0;
        List<double[]> line = resampleClosed(polyline, 0.5);
        for (int pass = 0; pass < 4; pass++) {
            line = smoothClosed(line, 6);
        }
        line = resampleClosed(line, spacing);
        if (line.size() < 20) {
            throw new RoadGraph.BuildException("ctsonnet.error.track_too_short");
        }
        // 最短の道をたどった線なので、きついコーナーでは内側の先端のすぐそばを通っている。道の真ん中へ寄せ直す
        for (int pass = 0; pass < 3; pass++) {
            line = resampleClosed(recenter(graph, new Frame(graph, line)), spacing);
        }
        Frame frame = new Frame(graph, line);
        int m = line.size();
        double[] x = frame.x;
        double[] z = frame.z;
        double[] y = frame.y;
        double[] rx = frame.rx;
        double[] rz = frame.rz;
        // 1 点だけ飛び出た幅（交差点や脇道）を信じない。前後の狭いほうへ寄せる
        double[] roadRight = minFilter(frame.wr, 2);
        double[] roadLeft = minFilter(frame.wl, 2);
        double[] tight = frame.tight();
        double[] wr = roadRight.clone();
        double[] wl = roadLeft.clone();
        for (int i = 0; i < m; i++) {
            wr[i] = Math.min(wr[i], clearWidth(graph, frame, i, 1.0, Math.abs(tight[i]), wr[i]));
            wl[i] = Math.min(wl[i], clearWidth(graph, frame, i, -1.0, Math.abs(tight[i]), wl[i]));
        }
        wr = minFilter(wr, 2);
        wl = minFilter(wl, 2);
        Track track = new Track(x, z, y, rx, rz, wr, wl, spacing);
        track.roadRight = roadRight;
        track.roadLeft = roadLeft;
        track.tight = tight;
        keepInsideGates(track, gates);
        return track;
    }

    /**
     * ゲートの近くでは、ゲートの端より外を「道幅」に入れない。
     *
     * <p>Kuruma は、車の真ん中がゲートの線の端と端の間を通ったときだけ数える。ゲートが路面の幅より短いと、
     * 端いっぱいを使う線や追い抜きがゲートの外を通ってしまい、チェックポイントを取りこぼす。
     * 急に狭くすると線が折れるので、ゲートから離れるほど少しずつ元の道幅に戻す。</p>
     */
    private static void keepInsideGates(Track track, List<Gate> gates) {
        int n = track.size();
        int[] at = GateWatch.indices(track, gates);
        for (int g = 0; g < at.length; g++) {
            Gate gate = gates.get(g);
            int c = at[g];
            double a = (gate.ax() - track.x[c]) * track.rightX[c] + (gate.az() - track.z[c]) * track.rightZ[c];
            double b = (gate.bx() - track.x[c]) * track.rightX[c] + (gate.bz() - track.z[c]) * track.rightZ[c];
            double right = Math.max(a, b);
            double left = -Math.min(a, b);
            if (right < 1.0 || left < 1.0) {
                // 中心線がゲートの中を通っていない（ふつうは起きない）。いじらない
                continue;
            }
            for (int k = -60; k <= 60; k++) {
                int i = Math.floorMod(c + k, n);
                double extra = Math.max(0.0, Math.abs(k) * track.spacing - 4.0) * 0.12;
                track.widthRight[i] = Math.min(track.widthRight[i], right + extra);
                track.widthLeft[i] = Math.min(track.widthLeft[i], left + extra);
            }
        }
    }

    /**
     * ゲートが横切っている道の「真ん中」 {x, z, y}。
     *
     * <p>ゲートの線に沿って路面を歩き、<b>路面の端からいちばん遠い点</b>を真ん中とする。端から端までの
     * 中点にすると、ピットや駐車場のように横へ続いている路面まで道幅に入ってしまい、真ん中が横へずれる。
     * そのずれが、ゲートのところで線を「くの字」に曲げていた（直線なのに AI が減速した）。</p>
     */
    private static double[] roadCrossing(RoadGraph graph, Gate gate, int index) {
        double cx = gate.centerX();
        double cz = gate.centerZ();
        int start = nodeNear(graph, cx, cz, gate.y());
        if (start < 0) {
            throw new RoadGraph.BuildException("ctsonnet.error.gate_not_on_road", index);
        }
        double y = graph.y(start);
        double[] along = gate.alongDirection();
        double plus = march(graph, cx, cz, y, along[0], along[1]);
        double minus = march(graph, cx, cz, y, -along[0], -along[1]);
        // ゲートの端より外は見ない（ゲートの外の広い路面に引っ張られないように）
        double half = Math.hypot(gate.bx() - gate.ax(), gate.bz() - gate.az()) * 0.5 + 2.0;
        plus = Math.min(plus, half);
        minus = Math.min(minus, half);
        double bestT = 0.0;
        double bestEdge = -1.0;
        for (double t = -minus; t <= plus; t += 0.25) {
            int node = graph.findAt(cx + along[0] * t, cz + along[1] * t, y, RoadGraph.STEP_TOLERANCE);
            if (node < 0) {
                continue;
            }
            double edge = graph.edgeDistance(node);
            // 同じくらいなら、ゲートの真ん中に近い方
            if (edge > bestEdge + 0.01 || (Math.abs(edge - bestEdge) <= 0.01 && Math.abs(t) < Math.abs(bestT))) {
                bestEdge = edge;
                bestT = t;
            }
        }
        // 端からの距離はマス目で測っているので、平らな尾根の上では少し揺れる。尾根の幅の真ん中を取る
        double lo = bestT;
        double hi = bestT;
        for (double t = bestT; t <= plus; t += 0.25) {
            int node = graph.findAt(cx + along[0] * t, cz + along[1] * t, y, RoadGraph.STEP_TOLERANCE);
            if (node < 0 || graph.edgeDistance(node) < bestEdge - 0.5) {
                break;
            }
            hi = t;
        }
        for (double t = bestT; t >= -minus; t -= 0.25) {
            int node = graph.findAt(cx + along[0] * t, cz + along[1] * t, y, RoadGraph.STEP_TOLERANCE);
            if (node < 0 || graph.edgeDistance(node) < bestEdge - 0.5) {
                break;
            }
            lo = t;
        }
        double offset = (lo + hi) * 0.5;
        return new double[]{cx + along[0] * offset, cz + along[1] * offset, y};
    }

    /**
     * 端の線で分かれた 2 本以上の道（本線とピットレーンなど）をゲートがまたいでいるとき、どちらを通るかを決める。
     * 前のゲートから次のゲートまで、このゲートを気にせずに走ったときに通るほうを選ぶ。
     */
    private static double[] throughLane(RoadGraph graph, List<Gate> gates, double[][] mids, int i) {
        Gate gate = gates.get(i);
        int n = gates.size();
        double[] along = gate.alongDirection();
        double half = Math.hypot(gate.bx() - gate.ax(), gate.bz() - gate.az()) * 0.5;
        List<double[]> lanes = new ArrayList<>();
        double begin = Double.NaN;
        for (double t = -half; t <= half + 0.3; t += 0.25) {
            boolean road = t <= half && graph.findAt(gate.centerX() + along[0] * t, gate.centerZ() + along[1] * t,
                    mids[i][2], RoadGraph.STEP_TOLERANCE) >= 0;
            if (road && Double.isNaN(begin)) {
                begin = t;
            } else if (!road && !Double.isNaN(begin)) {
                if (t - begin >= 2.0) {
                    lanes.add(new double[]{begin, t - 0.25});
                }
                begin = Double.NaN;
            }
        }
        if (lanes.size() < 2 || n < 2) {
            return mids[i];
        }
        Gate before = gates.get(Math.floorMod(i - 1, n));
        Gate after = gates.get((i + 1) % n);
        double[] mBefore = mids[Math.floorMod(i - 1, n)];
        double[] mAfter = mids[(i + 1) % n];
        int src = nodeNear(graph, mBefore[0] + before.forward()[0] * GATE_CLEARANCE,
                mBefore[1] + before.forward()[1] * GATE_CLEARANCE, mBefore[2]);
        int dst = nodeNear(graph, mAfter[0] - after.forward()[0] * GATE_CLEARANCE,
                mAfter[1] - after.forward()[1] * GATE_CLEARANCE, mAfter[2]);
        if (src < 0 || dst < 0) {
            return mids[i];
        }
        boolean[] blocked = new boolean[graph.size()];
        blockGate(graph, blocked, before, mBefore);
        blockGate(graph, blocked, after, mAfter);
        int[] path = findPath(graph, blocked, src, dst);
        if (path == null) {
            return mids[i];
        }
        double[] forward = gate.forward();
        for (int k = 1; k < path.length; k++) {
            double x = graph.x(path[k]) + 0.5 - gate.centerX();
            double z = graph.z(path[k]) + 0.5 - gate.centerZ();
            double px = graph.x(path[k - 1]) + 0.5 - gate.centerX();
            double pz = graph.z(path[k - 1]) + 0.5 - gate.centerZ();
            double t = x * along[0] + z * along[1];
            if (px * forward[0] + pz * forward[1] < 0 && x * forward[0] + z * forward[1] >= 0) {
                for (double[] lane : lanes) {
                    if (t >= lane[0] - 1.0 && t <= lane[1] + 1.0) {
                        double c = (lane[0] + lane[1]) * 0.5;
                        return new double[]{gate.centerX() + along[0] * c, gate.centerZ() + along[1] * c, mids[i][2]};
                    }
                }
            }
        }
        return mids[i];
    }

    /** ゲートの線（路面の端から端まで）を通れなくする。 */
    private static void blockGate(RoadGraph graph, boolean[] blocked, Gate gate, double[] mid) {
        double[] along = gate.alongDirection();
        double[] fwd = gate.forward();
        double y = mid[2];
        double plus = march(graph, mid[0], mid[1], y, along[0], along[1]) + 1.0;
        double minus = march(graph, mid[0], mid[1], y, -along[0], -along[1]) + 1.0;
        for (double t = -minus; t <= plus; t += 0.2) {
            for (double f = -0.4; f <= 0.41; f += 0.4) {
                double px = mid[0] + along[0] * t + fwd[0] * f;
                double pz = mid[1] + along[1] * t + fwd[1] * f;
                int node = graph.findAt(px, pz, y, RoadGraph.STEP_TOLERANCE);
                if (node >= 0) {
                    blocked[node] = true;
                }
            }
        }
    }

    /** (x, z) から (dx, dz) の向きに、路面が続く距離 [m]。 */
    private static double march(RoadGraph graph, double x, double z, double y, double dx, double dz) {
        double step = 0.25;
        double currentY = y;
        double d = 0.0;
        while (d < MAX_HALF_WIDTH) {
            double nd = d + step;
            int node = graph.findAt(x + dx * nd, z + dz * nd, currentY, RoadGraph.STEP_TOLERANCE);
            if (node < 0 || Math.abs(graph.y(node) - currentY) > graph.step() + 0.01) {
                break;
            }
            currentY = graph.y(node);
            d = nd;
        }
        return d;
    }

    /** 中心線の、点ごとの右向き・高さ・道幅。 */
    private static final class Frame {
        final double[] x;
        final double[] z;
        final double[] y;
        final double[] rx;
        final double[] rz;
        final double[] wr;
        final double[] wl;

        Frame(RoadGraph graph, List<double[]> line) {
            int m = line.size();
            x = new double[m];
            z = new double[m];
            y = new double[m];
            rx = new double[m];
            rz = new double[m];
            wr = new double[m];
            wl = new double[m];
            for (int i = 0; i < m; i++) {
                x[i] = line.get(i)[0];
                z[i] = line.get(i)[1];
                y[i] = line.get(i)[2];
            }
            for (int i = 0; i < m; i++) {
                int a = (i - 1 + m) % m;
                int b = (i + 1) % m;
                double tx = x[b] - x[a];
                double tz = z[b] - z[a];
                double len = Math.hypot(tx, tz);
                if (len < 1.0e-9) {
                    tx = 0;
                    tz = 1;
                    len = 1;
                }
                rx[i] = -tz / len;
                rz[i] = tx / len;
            }
            for (int i = 0; i < m; i++) {
                // 高さは路面の網から取り直す（なめらかにしたときに混ざるため）
                int node = nodeNear(graph, x[i], z[i], y[i]);
                if (node >= 0) {
                    y[i] = graph.y(node);
                }
                wr[i] = measure(graph, x[i], z[i], y[i], rx[i], rz[i]);
                wl[i] = measure(graph, x[i], z[i], y[i], -rx[i], -rz[i]);
            }
        }

        /** 点 from から to までに、向きがどれだけ変わるか [rad]。右へ曲がれば正。 */
        private double turn(int from, int to) {
            int a = Math.floorMod(from, x.length);
            int b = Math.floorMod(to, x.length);
            return Math.atan2(rz[b] * rx[a] - rx[b] * rz[a], rx[a] * rx[b] + rz[a] * rz[b]);
        }

        /**
         * コーナーのきつさ。右コーナーで正、左コーナーで負。半径 {@value #OPEN_RADIUS}m 以上で 0、
         * {@value #HAIRPIN_RADIUS}m 以下で 1。前後へ少し広げて、なめらかにしてある。
         */
        double[] tight() {
            int m = x.length;
            double[] raw = new double[m];
            for (int i = 0; i < m; i++) {
                double bend = turn(i - 7, i + 7) / 14.0;
                double t = (Math.abs(bend) - 1.0 / OPEN_RADIUS) / (1.0 / HAIRPIN_RADIUS - 1.0 / OPEN_RADIUS);
                // 前後あわせて大きく向きが変わる所だけ。合流などで線が少しうねっているだけの所は数えない
                double net = turn(i - 20, i) + turn(i, i + 20);
                double corner = (net * Math.signum(bend) - Math.toRadians(40.0)) / Math.toRadians(30.0);
                raw[i] = Math.signum(bend) * Math.max(0.0, Math.min(1.0, t)) * Math.max(0.0, Math.min(1.0, corner));
            }
            double[] wide = new double[m];
            for (int i = 0; i < m; i++) {
                for (int k = -8; k <= 8; k++) {
                    double v = raw[Math.floorMod(i + k, m)];
                    if (Math.abs(v) > Math.abs(wide[i])) {
                        wide[i] = v;
                    }
                }
            }
            return average(wide, 8);
        }
    }

    private static final double OPEN_RADIUS = 38.0;
    private static final double HAIRPIN_RADIUS = 16.0;

    private static double[] average(double[] v, int radius) {
        int n = v.length;
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            for (int k = -radius; k <= radius; k++) {
                out[i] += v[Math.floorMod(i + k, n)] / (2 * radius + 1);
            }
        }
        return out;
    }

    /** きついコーナーだけ、線を道の真ん中へ寄せる。 */
    private static List<double[]> recenter(RoadGraph graph, Frame frame) {
        int m = frame.x.length;
        double[] tight = frame.tight();
        double[] shift = new double[m];
        for (int i = 0; i < m; i++) {
            // 分かれ道で片側だけ大きく開いている所に引っ張られないように、広いほうは狭いほうの 4 倍までとみなす
            double r = Math.min(frame.wr[i], Math.max(6.0, frame.wl[i] * 4.0));
            double l = Math.min(frame.wl[i], Math.max(6.0, frame.wr[i] * 4.0));
            shift[i] = Math.max(-5.0, Math.min(5.0, (r - l) * 0.5)) * Math.min(1.0, Math.abs(tight[i]) * 1.5);
        }
        shift = average(average(shift, 5), 5);
        List<double[]> line = new ArrayList<>(m);
        for (int i = 0; i < m; i++) {
            line.add(new double[]{frame.x[i] + frame.rx[i] * shift[i], frame.z[i] + frame.rz[i] * shift[i], frame.y[i]});
        }
        return smoothClosed(line, 3);
    }

    /** 車の中心から路面の端まで、最低これだけ空ける [m]。 */
    private static final double EDGE_CLEAR = 1.4;
    /** 車の中心から壁まで、最低これだけ空ける [m]。 */
    private static final double WALL_CLEAR = 1.6;
    /** きついコーナーでは、車の鼻先や後ろの角が振れるぶん、壁からさらに離す [m]。 */
    private static final double WALL_SWING = 1.6;

    /**
     * 中心線から side の側へ、車が本当に走れる幅。
     *
     * <p>道幅は中心線に垂直な向きだけで測っているので、とがった島の先や、曲がりの内側では、
     * 「幅の中」でも斜め前の壁までは近いことがある。端と壁までの本当の距離で狭める。
     * きついコーナーの内側は、全車が同じ 1 点に集まって詰まらないように、道が広ければさらに空ける。</p>
     */
    private static double clearWidth(RoadGraph graph, Frame f, int i, double side, double tight, double width) {
        double wall = WALL_CLEAR + WALL_SWING * tight;
        double clear = -1.0;
        for (double o = 0.0; o <= width; o += 0.25) {
            int node = graph.findAt(f.x[i] + f.rx[i] * o * side, f.z[i] + f.rz[i] * o * side, f.y[i], 3.0);
            if (node < 0 || graph.edgeDistance(node) < EDGE_CLEAR || graph.wallDistance(node) < wall) {
                break;
            }
            clear = o;
        }
        // 真ん中でも足りないほど狭い道は、測ったままの幅を使う
        return clear < 0.0 ? width : clear + EDGE_CLEAR;
    }

    private static double measure(RoadGraph graph, double x, double z, double y, double dx, double dz) {
        return Math.max(0.5, march(graph, x, z, y, dx, dz));
    }

    private static int nodeNear(RoadGraph graph, double x, double z, double y) {
        int node = graph.findAt(x, z, y, 3.0);
        if (node >= 0) {
            return node;
        }
        // 境目の上なら、まわりの 8 マスから探す
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                node = graph.find(bx + dx, bz + dz, y, 3.0);
                if (node >= 0) {
                    return node;
                }
            }
        }
        return -1;
    }

    /** 真ん中を好む最短経路（A*）。通れない点は避ける。見つからなければ null。 */
    static int[] findPath(RoadGraph graph, boolean[] blocked, int src, int dst) {
        int size = graph.size();
        float[] cost = new float[size];
        int[] parent = new int[size];
        Arrays.fill(cost, Float.MAX_VALUE);
        Arrays.fill(parent, -1);
        boolean srcBlocked = blocked[src];
        boolean dstBlocked = blocked[dst];
        blocked[src] = false;
        blocked[dst] = false;
        RoadGraph.IntHeap heap = new RoadGraph.IntHeap(1024);
        double tx = graph.x(dst);
        double tz = graph.z(dst);
        cost[src] = 0.0F;
        heap.push(src, (float) Math.hypot(graph.x(src) - tx, graph.z(src) - tz));
        boolean found = false;
        while (!heap.isEmpty()) {
            float key = heap.topKey();
            int node = heap.pop();
            float h = (float) Math.hypot(graph.x(node) - tx, graph.z(node) - tz);
            if (key > cost[node] + h + 1.0e-3F) {
                continue;
            }
            if (node == dst) {
                found = true;
                break;
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    int next = graph.neighbor(node, dx, dz);
                    if (next < 0 || blocked[next]) {
                        continue;
                    }
                    // 斜めは、両脇のどちらかが通れなければ通さない（角をすり抜けない）
                    if (dx != 0 && dz != 0) {
                        int sideA = graph.neighbor(node, dx, 0);
                        int sideB = graph.neighbor(node, 0, dz);
                        if (sideA < 0 || sideB < 0 || blocked[sideA] || blocked[sideB]) {
                            continue;
                        }
                    }
                    double len = (dx != 0 && dz != 0) ? 1.41421356 : 1.0;
                    double edge = graph.edgeDistance(next);
                    float nc = cost[node] + (float) (len * (1.0 + CENTER_PREFERENCE / (0.5 + edge)));
                    if (nc < cost[next]) {
                        cost[next] = nc;
                        parent[next] = node;
                        float nh = (float) Math.hypot(graph.x(next) - tx, graph.z(next) - tz);
                        heap.push(next, nc + nh);
                    }
                }
            }
        }
        blocked[src] = srcBlocked;
        blocked[dst] = dstBlocked;
        if (!found) {
            return null;
        }
        List<Integer> reversed = new ArrayList<>();
        for (int node = dst; node != -1; node = parent[node]) {
            reversed.add(node);
        }
        int[] path = new int[reversed.size()];
        for (int i = 0; i < path.length; i++) {
            path[i] = reversed.get(path.length - 1 - i);
        }
        return path;
    }

    /** 閉じた折れ線を、一定の間隔で打ち直す。 */
    static List<double[]> resampleClosed(List<double[]> points, double spacing) {
        int n = points.size();
        double total = 0.0;
        double[] seg = new double[n];
        for (int i = 0; i < n; i++) {
            double[] a = points.get(i);
            double[] b = points.get((i + 1) % n);
            seg[i] = Math.hypot(b[0] - a[0], b[1] - a[1]);
            total += seg[i];
        }
        int count = Math.max(3, (int) Math.round(total / spacing));
        double step = total / count;
        List<double[]> out = new ArrayList<>(count);
        int i = 0;
        double acc = 0.0;
        for (int k = 0; k < count; k++) {
            double target = k * step;
            while (i < n - 1 && acc + seg[i] < target) {
                acc += seg[i];
                i++;
            }
            double[] a = points.get(i);
            double[] b = points.get((i + 1) % n);
            double t = seg[i] < 1.0e-9 ? 0.0 : (target - acc) / seg[i];
            t = Math.max(0.0, Math.min(1.0, t));
            out.add(new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t});
        }
        return out;
    }

    /** 閉じた折れ線を、前後 window 点の平均でならす。 */
    static List<double[]> smoothClosed(List<double[]> points, int window) {
        int n = points.size();
        List<double[]> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double sx = 0;
            double sz = 0;
            double sy = 0;
            int c = 0;
            for (int k = -window; k <= window; k++) {
                double[] p = points.get(((i + k) % n + n) % n);
                sx += p[0];
                sz += p[1];
                sy += p[2];
                c++;
            }
            out.add(new double[]{sx / c, sz / c, sy / c});
        }
        return out;
    }

    private static double[] minFilter(double[] v, int radius) {
        int n = v.length;
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double min = Double.MAX_VALUE;
            for (int k = -radius; k <= radius; k++) {
                min = Math.min(min, v[((i + k) % n + n) % n]);
            }
            out[i] = min;
        }
        return out;
    }
}
