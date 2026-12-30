// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import jp.ngt.ngtlib.renderer.model.MqoReader;
import java.util.*;
import java.util.function.Consumer;

final class Parsed implements MqoReader.Handler {
    final String text;
    final Set<String> textures = new LinkedHashSet<>();
    private final List<Consumer<MqoReader.Handler>> events = new ArrayList<>();

    Parsed(String text) {
        this.text = text;
        if (text.length() <= 2_000_000) MqoReader.read(text, this);
    }

    private void add(Consumer<MqoReader.Handler> event) {
        if (events.size() >= 80000) throw new IllegalArgumentException("MQO event limit");
        events.add(event);
    }

    public void material(int i, String name, String path, float r, float g, float b, float a) {
        addTexture(path);
        add(h -> h.material(i, name, path, r, g, b, a));
    }
    void addTexture(String path) {
        if(path!=null && textures.size()<32 && path.toLowerCase(Locale.ROOT).endsWith(".png"))
            textures.add(path);
    }
    public void objectStart(String name) { add(h -> h.objectStart(name)); }
    public void facet(float angle) { add(h -> h.facet(angle)); }
    public void mirrorAxis(int axis) { add(h -> h.mirrorAxis(axis)); }
    public void verticesStart() { add(h -> { Faces.nextObject(); h.verticesStart(); }); }
    public void vertex(float x, float y, float z) { add(h -> h.vertex(x, y, z)); }
    public void face(int n, int mat, int[] vertices, float[] uv) {
        int[] indices = vertices == null ? null : vertices.clone();
        float[] coords = uv == null ? null : uv.clone();
        add(h -> h.face(n, mat, indices, coords));
    }

    boolean hasEvents() { return !events.isEmpty(); }
    void replay(MqoReader.Handler handler) {
        if (events.isEmpty()) MqoReader.read(text, handler);
        else for (var event : events) event.accept(handler);
    }
}
