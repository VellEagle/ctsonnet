package com.velleagle.ctsonnet.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * ゲートのまわりのブロックを見て、どの種類を「路面」とみなすかを決める。
 *
 * <p>ラインは路面の幅より長めに引かれることが多く、端は芝生や仕切りのブロックにかかる。スタートラインの上には
 * 白線や市松模様が描かれている。そこで、ラインの真上だけでなく<b>前後 {@value #STRIP} ブロックまで見て、
 * ラインの真ん中あたりでたくさん使われている種類</b>を路面とみなす。白線などの塗装は路面の種類には入れず、
 * 路面にはさまれているものだけを {@link RoadGraph} が埋める。</p>
 *
 * @param <K> ブロックの種類（ゲームの中では Block、テストでは文字列）
 */
public final class RoadKinds<K> {

    /** ゲートの前後、何ブロックまで見るか。 */
    private static final int STRIP = 8;
    /** どれか 1 本のゲートの真ん中あたりで、この割合より多ければ路面。 */
    private static final double GATE_SHARE = 0.35;
    /** 全部のゲートを通して、いちばん多い種類のこの割合より多ければ路面（何種類かを混ぜて敷いた路面）。 */
    private static final double MIX_SHARE = 0.25;
    /** 真ん中の自然の地面がこの割合より多ければ、未舗装のコースとみなす。 */
    private static final double UNPAVED_SHARE = 0.5;
    /** 補助の路面が占めてよい広さ（いちばん多い路面との比）。これより広ければ、コースの外の地面かどうかを疑う。 */
    private static final double SIDE_AREA = 0.5;
    /** ゲートのまわりでの割合に比べて、この倍率より広く続いている種類は、コースの外の地面とみなす。 */
    private static final double SPRAWL = 3.0;
    /** 真ん中の路面とこれより高さが違う所は、仕切りの壁や段差の下とみなして数えない [m]。 */
    private static final double MAX_STEP = 0.6;

    /** できたコースと、路面とみなした種類。 */
    public record Built<K>(Track track, Set<K> road, List<Gate> gates) {
    }

    private final BlockReader<K> blocks;
    private final List<Gate> gates;
    private final Map<K, Integer> middle = new HashMap<>();
    private final Set<K> strong = new LinkedHashSet<>();
    private final Set<K> grounds = new HashSet<>();
    private int total;

    public RoadKinds(BlockReader<K> blocks, List<Gate> gates) {
        this.blocks = blocks;
        this.gates = gates;
        for (Gate gate : gates) {
            addGate(gate);
        }
    }

    private void addGate(Gate gate) {
        double[] forward = gate.forward();
        double len = Math.hypot(gate.bx() - gate.ax(), gate.bz() - gate.az());
        int steps = Math.max(1, (int) Math.ceil(len));
        List<BlockReader.Cell<K>> cells = new ArrayList<>();
        int y = (int) Math.floor(gate.y());
        for (int i = 0; i <= steps; i++) {
            double t = len < 1.0e-6 ? 0.5 : (double) i / steps;
            if (t < 0.25 || t > 0.75) {
                continue;
            }
            for (int f = -STRIP; f <= STRIP; f++) {
                int x = (int) Math.floor(gate.ax() + (gate.bx() - gate.ax()) * t + forward[0] * f);
                int z = (int) Math.floor(gate.az() + (gate.bz() - gate.az()) * t + forward[1] * f);
                BlockReader.Cell<K> cell = blocks.firstSolid(x, z, y + 2, y - 3);
                if (cell != null) {
                    cells.add(cell);
                }
            }
        }
        if (cells.isEmpty()) {
            return;
        }
        double[] tops = cells.stream().mapToDouble(BlockReader.Cell::top).sorted().toArray();
        double level = tops[tops.length / 2];
        Map<K, Integer> here = new HashMap<>();
        for (BlockReader.Cell<K> cell : cells) {
            if (Math.abs(cell.top() - level) > MAX_STEP) {
                continue;
            }
            here.merge(cell.kind(), 1, Integer::sum);
            middle.merge(cell.kind(), 1, Integer::sum);
            total++;
            if (cell.ground()) {
                grounds.add(cell.kind());
            }
        }
        here.forEach((kind, count) -> {
            if (count >= cells.size() * GATE_SHARE) {
                strong.add(kind);
            }
        });
    }

    /** 未舗装のコースか（真ん中の半分以上が土や芝生）。 */
    private boolean unpaved() {
        int ground = 0;
        for (K kind : grounds) {
            ground += middle.getOrDefault(kind, 0);
        }
        return ground >= total * UNPAVED_SHARE;
    }

    /** 路面とみなす種類。 */
    private Set<K> road() {
        boolean unpaved = unpaved();
        int most = Arrays.stream(middle.values().stream().mapToInt(Integer::intValue).toArray()).max().orElse(0);
        Set<K> set = new LinkedHashSet<>();
        middle.forEach((kind, count) -> {
            if ((strong.contains(kind) || count >= most * MIX_SHARE) && (unpaved || !grounds.contains(kind))) {
                set.add(kind);
            }
        });
        return set;
    }

    /** いちばん多い種類（コースの路面と信じてよいもの）。 */
    private K main(Set<K> from) {
        K most = null;
        for (K kind : from) {
            if (most == null || middle.get(kind) > middle.get(most)) {
                most = kind;
            }
        }
        return most;
    }

    /**
     * ゲートのまわりでは少ないのに、読んでみると広く続いている種類を外したもの。
     * 何種類かを混ぜて敷いた路面は、ゲートのまわりでも広さでも同じような割合になるので残る。
     */
    private Set<K> trim(Set<K> road, Map<K, Integer> hits) {
        K main = main(road);
        double area = hits.getOrDefault(main, 0);
        double share = middle.get(main);
        Set<K> trimmed = new LinkedHashSet<>();
        for (K kind : road) {
            double allowed = Math.max(SIDE_AREA, SPRAWL * middle.get(kind) / share);
            if (kind.equals(main) || hits.getOrDefault(kind, 0) <= area * allowed) {
                trimmed.add(kind);
            }
        }
        return trimmed;
    }

    /**
     * 路面の種類を決めながら、コースを作る。広がりすぎたら、疑わしい種類を外してやり直す。
     *
     * @param name 種類の名前（読みきれなかったときの説明に添える）
     */
    public Built<K> build(int scanRadius, int maxNodes, Function<K, String> name) {
        return build(scanRadius, maxNodes, name,
                probe -> new Built<>(TrackBuilder.build(gates, probe, scanRadius, maxNodes), null, gates));
    }

    /** 路面の読み方の数（{@link #survey} の attempt）。 */
    public static final int ATTEMPTS = TrackBuilder.READINGS.length;

    /**
     * スタートライン（最初のゲート）から続く路面を読む。ルート探しは {@link CourseSurvey} で。
     *
     * @param attempt 0 から。1 周できる道が見つからなければ、1 つずつ増やして読み直す（線をまたぐ幅を広げる）
     */
    public CourseSurvey survey(int scanRadius, int maxNodes, Function<K, String> name, int attempt) {
        List<RoadGraph> graphs = new ArrayList<>();
        Gate start = gates.get(0);
        build(scanRadius, maxNodes, name, probe -> {
            graphs.add(TrackBuilder.survey(start, probe, scanRadius, maxNodes, TrackBuilder.READINGS[attempt]));
            return new Built<>(null, null, gates);
        });
        return new CourseSurvey(graphs, start);
    }

    private Built<K> build(int scanRadius, int maxNodes, Function<K, String> name, Function<RoadProbe, Built<K>> maker) {
        Set<K> road = road();
        if (road.isEmpty()) {
            throw new RoadGraph.BuildException("ctsonnet.error.no_road_at_gate");
        }
        Built<K> built = null;
        while (true) {
            Map<K, Integer> hits = new HashMap<>();
            boolean tooLarge = false;
            try {
                Built<K> made = maker.apply(new RoadSurface<>(blocks, road, hits));
                built = new Built<>(made.track(), road, made.gates());
            } catch (RoadGraph.BuildException e) {
                tooLarge = "ctsonnet.error.road_too_large".equals(e.key);
                if (built != null) {
                    // 種類を減らしたら道がつながらなくなった。減らす前のものを使う
                    return built;
                }
                if (!tooLarge) {
                    throw e;
                }
            }
            Set<K> next = trim(road, hits);
            if (next.equals(road)) {
                if (!tooLarge) {
                    return built;
                }
                next = Set.of(main(road));
                if (next.equals(road)) {
                    throw new RoadGraph.BuildException("ctsonnet.error.road_too_large", maxNodes,
                            String.join(", ", road.stream().map(name).toList()));
                }
            }
            road = next;
        }
    }
}
