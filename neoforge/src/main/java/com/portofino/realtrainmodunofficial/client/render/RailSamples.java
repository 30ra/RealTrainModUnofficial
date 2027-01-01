package com.portofino.realtrainmodunofficial.client.render;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import jp.ngt.ngtlib.renderer.GLRecorder;
import jp.ngt.rtm.render.RailPartsRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.HashMap;

/** A fixed recorder belongs to one rail part and is replaced on each new recording. */
final class RailSamples {
    static final RailSamples DIRECT = new RailSamples(new int[0], 0);
    private final int[] slots;
    private final int[] values;

    private RailSamples(int[] slots, int unique) {
        this.slots = slots;
        values = new int[unique];
    }

    static RailSamples prepare(GLRecorder recorder) {
        var commands = recorder.getCommands();
        if (commands.size() > 32768) return DIRECT;
        var positions = new HashMap<BlockPos, Integer>();
        var order = new IntArrayList();
        for (var cmd : commands) {
            if (cmd.op != GLRecorder.Op.BRIGHTNESS || !(cmd.payload instanceof double[] xyz)) continue;
            var pos = BlockPos.containing(xyz[0], xyz[1] + 0.25D, xyz[2]);
            order.add(positions.computeIfAbsent(pos, ignored -> positions.size()));
        }
        if (positions.isEmpty() || positions.size() * 4 > order.size() * 3) return DIRECT;
        return new RailSamples(order.toIntArray(), positions.size());
    }

    boolean refresh(GLRecorder recorder, Level level) {
        return refresh(recorder, (x, y, z) -> RailPartsRenderer.sampleBrightness(level, x, y, z));
    }

    boolean refresh(GLRecorder recorder, GLRecorder.BrightnessSampler sampler) {
        if (this == DIRECT) return recorder.resampleBrightness(sampler);
        // Slots are numbered by first occurrence. Read fresh values on each pass.
        return recorder.resampleBrightness(new GLRecorder.BrightnessSampler() {
            private int index;
            private int filled;

            @Override
            public int sample(double x, double y, double z) {
                int slot = slots[index++];
                if (slot == filled) {
                    values[slot] = sampler.sample(x, y, z);
                    filled++;
                }
                return values[slot];
            }
        });
    }
}
