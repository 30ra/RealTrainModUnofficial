package com.portofino.realtrainmodunofficial.client.render;

import jp.ngt.ngtlib.renderer.GLRecorder;
import java.util.ArrayList;
import java.util.List;

/** Static replay only. Ranges follow commands, even when two samples currently agree. */
final class RailRelight {
    private record Span(int start, GLRecorder.Cmd command) {
        int light(int ambient) { return command == null ? ambient : (int) command.a; }
    }

    private final ArrayList<Span> spans = new ArrayList<>();

    void begin(int start, GLRecorder.Cmd command) {
        if (!spans.isEmpty() && spans.getLast().start == start) spans.removeLast();
        if (spans.isEmpty() || spans.getLast().command != command) spans.add(new Span(start, command));
    }

    boolean matches(MeshCapture.Sink sink, int ambient) {
        if (spans.isEmpty()) return false;
        int end = sink.count;
        for (int i = spans.size() - 1; i >= 0; i--) {
            Span span = spans.get(i);
            int expected = span.light(ambient);
            for (int v = span.start; v < end; v++)
                if (sink.meta[v * 3 + 1] != expected) return false;
            end = span.start;
        }
        return end == 0;
    }

    static List<MeshCapture.Section> update(List<MeshCapture.Section> mesh, int ambient) {
        List<MeshCapture.Section> result = mesh;
        for (int index = 0; index < mesh.size(); index++) {
            var section = mesh.get(index);
            var old = section.vertices();
            var spans = old.ranges.spans;
            MeshCapture.Sink copy = null;
            int end = old.count;
            for (int i = spans.size() - 1; i >= 0; i--) {
                Span span = spans.get(i);
                int light = span.light(ambient);
                if (span.start < end && old.meta[span.start * 3 + 1] != light) {
                    if (copy == null) {
                        copy = new MeshCapture.Sink(0);
                        copy.count = old.count;
                        copy.data = old.data;
                        copy.meta = old.meta.clone();
                        copy.ranges = old.ranges;
                    }
                    for (int v = span.start; v < end; v++) copy.meta[v * 3 + 1] = light;
                }
                end = span.start;
            }
            if (copy != null) {
                if (result == mesh) result = new ArrayList<>(mesh);
                result.set(index, new MeshCapture.Section(section.renderType(), copy));
            }
        }
        return result;
    }
}
