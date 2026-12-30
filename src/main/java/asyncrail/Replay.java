// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.
// RTMU-derived portions: Copyright (c) 2026 325-Sunnygo and upstream contributors.
// Modified through 2026-12-30. Adapted RTMU MqoModel.emitBatch/normalizeNormal and replay command handling; see CHANGES.md.

package asyncrail;

import asyncrail.mixin.*;
import com.mojang.blaze3d.vertex.*;
import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader;
import com.portofino.realtrainmodunofficial.client.render.VertexWriter;
import jp.ngt.ngtlib.renderer.*;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Quaternionf;
import java.util.*;
import java.util.function.BiConsumer;

/** Resolve materials on the client. Workers receive copied geometry and value-only commands. */
public final class Replay implements MultiBufferSource {
    private final List<BiConsumer<PoseStack,BufferBuilder[]>> commands = new ArrayList<>();
    private final Map<RenderType,Integer> slots = new LinkedHashMap<>();
    private final List<VertexFormat> formats = new ArrayList<>();
    private final List<VertexFormat.Mode> modes = new ArrayList<>();
    private final Map<int[],int[]> indices = new IdentityHashMap<>();
    private final Map<float[],float[]> copies = new IdentityHashMap<>();
    private final int[] counts = new int[32];
    private int total;
    private final boolean[] eligible=new boolean[32];
    private final int[] saved=new int[32];
    private final Geometry.Indices[] indexStreams=new Geometry.Indices[32];

    @Override public VertexConsumer getBuffer(RenderType type) {
        throw new UnsupportedOperationException("Unrecorded vertex path");
    }

    static Replay prepare(PartView part, int light, int overlay) {
        GLRecorder recorder = part.asyncrailRecorder();
        if (recorder == null || recorder.isViewDependent() || recorder.getCommands().size() > 32768) return null;
        Replay plan = new Replay();
        var previous = LegacyRenderState.playback();
        boolean capture = MqoModelLoader.captureMode;
        MqoModelLoader.captureMode = true;
        try {
            if (!plan.compile(recorder, part.asyncrailModel(), light, overlay)) return null;
            // Release references to the original model before handing the plan to the worker.
            plan.copies.clear();
            plan.indices.clear();
            return plan.total > 0 ? plan : null;
        } finally {
            LegacyRenderState.setPlayback(previous);
            MqoModelLoader.captureMode = capture;
        }
    }

    @SuppressWarnings("unchecked")
    boolean compile(GLRecorder recorder, MqoModelLoader.MqoModel model, int defaultLight, int overlay) {
        int depth = 0;
        int light = defaultLight;
        PoseStack identity = new PoseStack();
        for (var cmd : recorder.getCommands()) {
            float x = cmd.a, y = cmd.b, z = cmd.c;
            switch (cmd.op) {
                case PUSH -> {
                    if (++depth > 128) return false;
                    commands.add((pose, out) -> pose.pushPose());
                }
                case POP -> {
                    if (--depth < 0) return false;
                    commands.add((pose, out) -> pose.popPose());
                }
                case TRANSLATE -> commands.add((pose, out) -> pose.translate(x,y,z));
                case SCALE -> commands.add((pose, out) -> pose.scale(x,y,z));
                case ROTATE -> {
                    if (!(cmd.payload instanceof Quaternionf q)) return false;
                    Quaternionf rotation = new Quaternionf(q);
                    commands.add((pose, out) -> pose.mulPose(rotation));
                }
                case COLOR -> {
                    if (x != 1 || y != 1 || z != 1 || cmd.d != 1) return false;
                }
                case BRIGHTNESS -> light = x < 0 ? defaultLight : (int)x;
                case RENDER_GROUPS, RENDER_PARTS -> {
                    if (!(cmd.payload instanceof Set<?> groups) || cmd.partsRef instanceof jp.ngt.rtm.render.ActionParts)
                        return false;
                    if (cmd.state != null && (cmd.state.textureU()!=0 || cmd.state.textureV()!=0)) return false;
                    LegacyRenderState.setPlayback(cmd.state);
                    model.renderNamedGroups(identity, this, light, overlay, false, (Set<String>)groups, null);
                }
                default -> { return false; }
            }
        }
        return depth == 0;
    }

    public void draw(BatchView batch, RenderType type, boolean triangles, int light, int overlay,
                     int r, int g, int b, int a, boolean interior) {
        int[] order = triangles ? batch.asyncrailIndices() : null;
        int count = triangles ? order.length : batch.asyncrailCount();
        VertexFormat.Mode mode = triangles ? VertexFormat.Mode.TRIANGLES : VertexFormat.Mode.QUADS;
        if (interior || type.mode()!=mode || count<=0 || count%(triangles ? 3 : 4)!=0 ||
            count > 262144-total || commands.size() >= 65536 ||
            (type.format()!=DefaultVertexFormat.BLOCK && type.format()!=DefaultVertexFormat.NEW_ENTITY))
            throw new UnsupportedOperationException();
        int slot = slots.computeIfAbsent(type, key -> {
            if (formats.size() == counts.length) throw new UnsupportedOperationException();
            formats.add(key.format());
            modes.add(mode);
            return formats.size()-1;
        });
        if((Features.indexing || Geometry.extras) && counts[slot]==0 && triangles && type.format()==DefaultVertexFormat.NEW_ENTITY
                && type.format().getVertexSize()==36){
            var tex=batch.asyncrailTexture();
            eligible[slot]=tex!=null && (type==com.portofino.realtrainmodunofficial.client.render.RtmuRenderTypes.entityCutoutTriangles(tex)
                || type==com.portofino.realtrainmodunofficial.client.render.RtmuRenderTypes.entityCutoutNoCullTriangles(tex));
        }
        total += count;
        counts[slot] += count;
        float[] source = batch.asyncrailVertices();
        if (source.length != batch.asyncrailCount()*8 || source.length > 2097152) throw new UnsupportedOperationException();
        float[] vertices = copies.computeIfAbsent(source, data -> data.clone());
        int[] sequence = order == null ? null : indices.computeIfAbsent(order, data -> data.clone());
        if(Features.indexing && eligible[slot])saved[slot]+=count-batch.asyncrailCount();
        commands.add((pose, out) -> {
            var stream=indexStreams[slot];
            emit(pose,out[slot],vertices,stream==null?sequence:stream.compress(sequence),light,overlay,r,g,b,a);
        });
    }

    static void emit(PoseStack pose, VertexConsumer out, float[] data, int[] order, int light, int overlay,
                     int r, int g, int b, int a) {
        var matrix = pose.last().pose();
        var norm = pose.last().normal();
        int count = order == null ? data.length / 8 : order.length;
        int last=-1;
        float x=0,y=0,z=0;
        for (int vertex=0; vertex<count; vertex++) {
            int i = 8 * (order == null ? vertex : order[vertex]);
            if (!Features.share || last<0 || !sameNormal(data,i,last)) {
                float nx=data[i+3], ny=data[i+4], nz=data[i+5];
                x=norm.m00()*nx+norm.m10()*ny+norm.m20()*nz;
                y=norm.m01()*nx+norm.m11()*ny+norm.m21()*nz;
                z=norm.m02()*nx+norm.m12()*ny+norm.m22()*nz;
                float length=x*x+y*y+z*z;
                if (length <= 1.0E-8F) {
                    x=0; y=1; z=0;
                } else {
                    float scale=(float)(1.0D/Math.sqrt(length));
                    x*=scale; y*=scale; z*=scale;
                }
                last=i;
            }
            VertexWriter.addVertex(out,matrix,data[i],data[i+1],data[i+2])
                .setColor(r,g,b,a).setUv(data[i+6],data[i+7]).setOverlay(overlay).setLight(light).setNormal(x,y,z);
        }
    }

    private static boolean sameNormal(float[] data, int a, int b) {
        for(int k=3;k<6;k++)
            if(Float.floatToRawIntBits(data[a+k])!=Float.floatToRawIntBits(data[b+k])) return false;
        return true;
    }

    List<Packing.Packed> run() {
        List<ByteBufferBuilder> memory = new ArrayList<>();
        BufferBuilder[] buffers = new BufferBuilder[formats.size()];
        try {
            for (int i=0; i<buffers.length; i++) {
                VertexFormat format = formats.get(i);
                if(Features.indexing && eligible[i] && saved[i]*36>counts[i]*VertexFormat.IndexType.least(counts[i]).bytes)
                    indexStreams[i]=new Geometry.Indices(counts[i]);
                var storage = new ByteBufferBuilder(counts[i]*format.getVertexSize());
                memory.add(storage);
                buffers[i] = new BufferBuilder(storage, modes.get(i), format);
            }
            PoseStack pose = new PoseStack();
            for (var command : commands) command.accept(pose, buffers);
            List<Packing.Packed> result = new ArrayList<>();
            for (var entry : slots.entrySet()) {
                try (MeshData mesh = buffers[entry.getValue()].buildOrThrow()) {
                    byte[] bytes = new byte[mesh.vertexBuffer().remaining()];
                    mesh.vertexBuffer().get(bytes);
                    int slot=entry.getValue();
                    if(eligible[slot])for(int off=35;off<bytes.length;off+=36)bytes[off]=0;
                    var raw=new Packing.Packed(entry.getKey(),mesh.drawState(),bytes);
                    result.add(Geometry.finish(raw,indexStreams[slot],eligible[slot]));
                }
            }
            return result;
        } finally {
            memory.forEach(ByteBufferBuilder::close);
        }
    }
}
