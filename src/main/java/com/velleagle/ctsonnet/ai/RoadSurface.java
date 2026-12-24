package com.velleagle.ctsonnet.ai;

import java.util.Map;
import java.util.Set;

/** 決めた種類のブロックだけを路面として読む。 */
public final class RoadSurface<K> implements RoadProbe {
    private final BlockReader<K> blocks;
    private final Set<K> road;
    /** 路面として読んだ数（種類ごと）。 */
    private final Map<K, Integer> hits;

    public RoadSurface(BlockReader<K> blocks, Set<K> road, Map<K, Integer> hits) {
        this.blocks = blocks;
        this.road = road;
        this.hits = hits;
    }

    private BlockReader.Cell<K> cell(int x, int z, double nearY) {
        // 上は 1 ブロックの段差まで見る（それより上を見ると、低いトンネルの天井を路面と取り違える）
        int y = (int) Math.floor(nearY);
        return blocks.firstSolid(x, z, y + 1, y - 3);
    }

    @Override
    public double surfaceY(int x, int z, double nearY) {
        BlockReader.Cell<K> cell = cell(x, z, nearY);
        if (cell == null || !road.contains(cell.kind())) {
            return Double.NaN;
        }
        hits.merge(cell.kind(), 1, Integer::sum);
        return cell.top();
    }

    @Override
    public double topY(int x, int z, double nearY) {
        BlockReader.Cell<K> cell = cell(x, z, nearY);
        return cell == null ? Double.NaN : cell.top();
    }

    @Override
    public double paintY(int x, int z, double nearY) {
        BlockReader.Cell<K> cell = cell(x, z, nearY);
        return cell == null || cell.ground() || road.contains(cell.kind()) ? Double.NaN : cell.top();
    }
}
