package com.portofino.realtrainmodunofficial.client.render;

import jp.ngt.ngtlib.renderer.GLRecorder;
import jp.ngt.rtm.rail.util.RailMapBasic;
import jp.ngt.rtm.rail.util.RailPosition;
import net.minecraft.core.BlockPos;

public final class RailLightingRegression {
    public static void verify() {
        var recorder = new GLRecorder();
        recorder.sampledBrightness(16, 1, 0, 0);
        recorder.sampledBrightness(16, 2, 0, 0);
        var sink = new MeshCapture.Sink(4);
        sink.count = 4;
        sink.ranges = new RailRelight();
        sink.ranges.begin(0, recorder.getCommands().get(0));
        sink.ranges.begin(2, recorder.getCommands().get(1));
        sink.ranges.begin(3, null);
        for (int v = 0; v < 4; v++) sink.meta[v * 3 + 1] = 16;
        if (!sink.ranges.matches(sink, 16)) throw new AssertionError("capture");
        var mesh = java.util.List.of(new MeshCapture.Section(null, sink));
        if (RailRelight.update(mesh, 16) != mesh) throw new AssertionError("unchanged");
        recorder.resampleBrightness((x,y,z) -> x == 1 ? 32 : 16);
        var updated = RailRelight.update(mesh, 48);
        var lit = updated.getFirst().vertices();
        if (lit.data != sink.data || lit.meta == sink.meta || lit.meta[1] != 32 || lit.meta[4] != 32
                || lit.meta[7] != 16 || lit.meta[10] != 48 || sink.meta[1] != 16
                || !lit.ranges.matches(lit, 48) || RailRelight.update(updated, 48) != updated)
            throw new AssertionError("mixed lighting");
        lit.meta[4] = 64;
        if (lit.ranges.matches(lit, 48)) throw new AssertionError("unexpected vertex light");
        var start = RailPosition.free(-155.25, 65.75, -59.5, 35, 0, 0);
        var end = RailPosition.free(-38.25, 83.625, 23.5, 215, 0, 0);
        start.anchorLengthHorizontal = 40;
        end.anchorLengthHorizontal = 28;
        var map = new RailMapBasic(start, end, 0);
        for (int split : new int[]{1, 37, 256}) {
            var before = map.lightPath(split);
            for (int pass = 0; pass < 6; pass++) {
                if (pass == 2) start.cantCenter += 17;
                if (pass == 3) end.cantEdge -= 6;
                if (pass == 4) map.rebuild();
                var path = map.lightPath(split);
                if ((path == before) != (pass < 2 || pass == 5)) throw new AssertionError("path lifetime");
                long seed = Long.MAX_VALUE - pass;
                long expected = seed;
                int frame = pass;
                for (int i = 0; i <= split; i++) {
                    double[] point = map.getRailPos(split, i);
                    var pos = BlockPos.containing(point[1], map.getRailHeight(split, i) + .25, point[0]);
                    expected = expected * 31L + (pos.hashCode() ^ frame);
                }
                if (path.apply(seed, p -> p.hashCode() ^ frame) != expected) throw new AssertionError("signature");
                before = path;
            }
        }
        var control = new GLRecorder();
        var actual = new GLRecorder();
        for (int i = 0; i < 4096; i++) {
            double x = i % 32 - 16.25;
            double y = i % 64 < 32 ? -.25001 : -.25;
            control.sampledBrightness(0, x, y, -1.5);
            actual.sampledBrightness(0, x, y, -1.5);
        }
        var samples = RailSamples.prepare(actual);
        for (int frame : new int[]{0, 0, 2, 3, 3, 5, 6, 7}) {
            int[] calls = {0};
            GLRecorder.BrightnessSampler reader = (x,y,z) ->
                (BlockPos.containing(x,y+.25,z).hashCode() ^ frame) & 0xffff;
            boolean changed = samples.refresh(actual, (x,y,z) -> {
                calls[0]++;
                return reader.sample(x,y,z);
            });
            if (changed != control.resampleBrightness(reader) || control.revision() != actual.revision()
                    || calls[0] != 64) throw new AssertionError("refresh");
            for (int i = 0; i < 4096; i++)
                if (actual.getCommands().get(i).a != control.getCommands().get(i).a) throw new AssertionError(i);
        }
        System.out.println("Rail lighting verified: 18 path checks, 4096 -> 64 samples, 8 revisions compared");
    }
}
