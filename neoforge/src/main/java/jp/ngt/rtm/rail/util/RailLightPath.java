package jp.ngt.rtm.rail.util;

import net.minecraft.core.BlockPos;
import java.util.LinkedHashMap;
import java.util.function.ToIntFunction;

/** Fold repeated positions with the same long overflow as sequential h = 31*h + light. */
public final class RailLightPath {
    private final int splits;
    private final float start, center, end;
    private final BlockPos[] positions;
    private final long[] weights;
    private final long multiplier;

    RailLightPath(RailMapBasic map, int splits) {
        this.splits = splits;
        start = map.startRP.cantEdge;
        center = map.startRP.cantCenter;
        end = map.endRP.cantEdge;
        var slots = new LinkedHashMap<BlockPos, Integer>();
        int[] order = new int[splits + 1];
        for (int i = 0; i <= splits; i++) {
            double[] point = map.getRailPos(splits, i);
            var pos = BlockPos.containing(point[1], map.getRailHeight(splits, i) + 0.25D, point[0]);
            order[i] = slots.computeIfAbsent(pos, ignored -> slots.size());
        }
        positions = slots.keySet().toArray(BlockPos[]::new);
        weights = new long[positions.length];
        long power = 1;
        for (int i = splits; i >= 0; i--) {
            weights[order[i]] += power;
            power *= 31L;
        }
        multiplier = power;
    }

    boolean matches(RailMapBasic map, int count) {
        return splits == count && start == map.startRP.cantEdge
            && center == map.startRP.cantCenter && end == map.endRP.cantEdge;
    }

    public long apply(long previous, ToIntFunction<BlockPos> reader) {
        long result = previous * multiplier;
        for (int i = 0; i < positions.length; i++) {
            result += weights[i] * reader.applyAsInt(positions[i]);
        }
        return result;
    }
}
