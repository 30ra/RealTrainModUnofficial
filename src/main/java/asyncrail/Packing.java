// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.
// RTMU-derived portions: Copyright (c) 2026 325-Sunnygo and upstream contributors.
// Modified through 2026-12-30. Adapted RTMU MeshCapture.Source.upload vertex packing; see CHANGES.md.

package asyncrail;

import asyncrail.mixin.*;
import com.mojang.blaze3d.vertex.*;
import com.portofino.realtrainmodunofficial.client.render.MeshCapture;
import net.minecraft.client.renderer.RenderType;
import org.lwjgl.system.MemoryUtil;
import java.util.*;
import java.util.concurrent.*;

public final class Packing {
    private static final Executor CPU = AsyncRail.worker("RTMU rail vertices", 3);
    private static final Map<Object, Job> jobs = new IdentityHashMap<>();
    private static final boolean disabled = Boolean.getBoolean("asyncrail.disableMesh");
    private static int frame;
    private static volatile Object epoch=new Object();
    private static Object appliedEpoch=epoch;
    public static void modelsChanged(){epoch=new Object();}

    private static final Admission admission=new Admission();
    static boolean idle(){return jobs.isEmpty();}
    public static boolean postpone(Object part){
        if(disabled || ((PartView)part).asyncrailMesh()!=null)return false;
        if(!UploadBudget.available())return true;
        if(fallback.contains(part))return false;
        return admission.postpone(part,frame,jobs.size()>=3);
    }

    record Input(RenderType type, VertexFormat.Mode mode, VertexFormat format,
                 int count, float[] data, int[] meta) {}
    record Packed(RenderType type, MeshData.DrawState state, byte[] bytes, byte[] elements,
                  boolean eligible) {
        Packed(RenderType type, MeshData.DrawState state, byte[] bytes){this(type,state,bytes,null,false);}
        int size(){return bytes.length+(elements==null?0:elements.length);}
    }
    record Job(Object recorder, int light, int overlay, int started,
               CompletableFuture<List<Packed>> result,Object generation,List<MeshCapture.Section> staged,List<VboTransfer> partial) {
        void discard() {
            result.cancel(false);
            staged.forEach(MeshCapture.Section::close);
            staged.clear();
            partial.forEach(VboTransfer::close);
            partial.clear();
        }
        Job(Object recorder,int light,int overlay,int started,CompletableFuture<List<Packed>> result){
            this(recorder,light,overlay,started,result,epoch,new ArrayList<>(),new ArrayList<>());
        }
    }

    public static void tick() {
        UploadBudget.begin(System.nanoTime());
        frame++;
        if(appliedEpoch!=epoch){
            appliedEpoch=epoch;
            resetMeshes();
        }
        GpuPools.tick();
        Lights.tick();
        if(Geometry.extras)Regions.tick();
        if((frame&15)==0)admission.expire(frame);
        if (frame % 300 == 0) {
            Assets.releaseUnused();
            Signs.releaseUnused();
        }
        jobs.entrySet().removeIf(entry -> {
            if (frame - entry.getValue().started <= 120 || !entry.getValue().partial.isEmpty() && frame-entry.getValue().started<=600) return false;
            entry.getValue().discard();
            fallback.add(entry.getKey());
            return true;
        });
    }
    public static void clear() {
        modelsChanged();
        appliedEpoch=epoch;
        resetMeshes();
        Assets.reset();
        Signs.reset();
    }
    private static void resetMeshes() {
        admission.clear();
        Lights.clear();
        if(Geometry.extras)Regions.clear();
        jobs.values().forEach(Job::discard);
        jobs.clear();
        fallback.clear();
        GpuPools.clearVbo();
    }
    public static void afterLight(Object part, boolean dirty, boolean stale) {
        if (dirty || stale || !Features.keepMesh) invalidate(part);
    }
    public static void invalidate(Object part) {
        var removed=jobs.remove(part);
        if(removed!=null){
            removed.discard();
            fallback.add(part);
        }
    }

    private static final boolean disableReplay = Boolean.getBoolean("asyncrail.disableReplay");

    public static boolean startReplay(Object part, int light, int overlay) {
        if (disabled || disableReplay || jobs.size() >= 3 || fallback.contains(part)) return false;
        PartView view = (PartView)part;
        if (view.asyncrailMesh() != null) return false;
        try {
            Replay plan = Replay.prepare(view, light, overlay);
            if (plan == null) return false;
            var result = CompletableFuture.supplyAsync(plan::run, CPU);
            jobs.put(part, new Job(view.asyncrailRecorder(), light, overlay, frame, result));
            return true;
        } catch (RuntimeException unsupported) {
            return false;
        }
    }

    public static List<MeshCapture.Section> submit(MeshCapture.Source source, Object part, int light, int overlay) {
        long size = source.totalVertices();
        PartView view = (PartView) part;
        if (disabled || view.asyncrailMesh() != null || jobs.size() >= 3 || size < 512 || size > 262144)
            return source.upload();

        // Capture is complete. The original sink arrays have no further writers.
        List<Input> inputs = new ArrayList<>();
        var sinks = ((SourceView)(Object) source).asyncrailSinks();
        if (sinks.size() > 32) return source.upload();
        for (var entry : sinks.entrySet()) {
            RenderType type = entry.getKey();
            SinkView sink = (SinkView) entry.getValue();
            if (sink.asyncrailCount() == 0) continue;
            if (type.mode() != VertexFormat.Mode.QUADS ||
                (type.format() != DefaultVertexFormat.NEW_ENTITY && type.format() != DefaultVertexFormat.BLOCK))
                return source.upload();
            inputs.add(new Input(type, type.mode(), type.format(), sink.asyncrailCount(),
                sink.asyncrailData(), sink.asyncrailMeta()));
        }
        try {
            var result = CompletableFuture.supplyAsync(() -> inputs.stream().map(Packing::pack).toList(), CPU);
            jobs.put(part, new Job(view.asyncrailRecorder(), light, overlay, frame, result));
            // A null mesh makes RTMU revisit this part within its normal frame budget.
            return null;
        } catch (RejectedExecutionException busy) {
            return source.upload();
        }
    }

    static Packed pack(Input input) {
        int bytes = Math.multiplyExact(input.count, input.format.getVertexSize());
        try (ByteBufferBuilder storage = new ByteBufferBuilder(bytes)) {
            BufferBuilder builder = new BufferBuilder(storage, input.mode, input.format);
            for (int i = 0; i < input.count; i++) {
                int f = i * 8;
                int m = i * 3;
                int color = input.meta[m];
                float[] data = input.data;
                builder.addVertex(data[f], data[f+1], data[f+2])
                    .setColor(color >> 16 & 255, color >> 8 & 255, color & 255, color >>> 24)
                    .setUv(data[f+3], data[f+4])
                    .setOverlay(input.meta[m+2]).setLight(input.meta[m+1])
                    .setNormal(data[f+5], data[f+6], data[f+7]);
            }
            try (MeshData mesh = builder.buildOrThrow()) {
                byte[] copy = new byte[mesh.vertexBuffer().remaining()];
                mesh.vertexBuffer().get(copy);
                return new Packed(input.type, mesh.drawState(), copy);
            }
        }
    }

    // null means no job, empty Optional means pending.
    public static Optional<List<MeshCapture.Section>> poll(Object part, int light, int overlay) {
        Job job = jobs.get(part);
        if (job == null) return null;
        if (job.generation!=epoch || job.recorder != ((PartView) part).asyncrailRecorder() || job.light != light || job.overlay != overlay) {
            invalidate(part);
            return null;
        }
        if (!job.result.isDone()) return Optional.empty();
        try {
            List<Packed> parts = job.result.join();
            while (job.staged.size() < parts.size()) {
                if (!UploadBudget.available()) return Optional.empty();
                Packed packed=parts.get(job.staged.size());
                if(!job.partial.isEmpty() || VboTransfer.supports(packed)) {
                    if(job.partial.isEmpty())job.partial.add(new VboTransfer(packed));
                    VertexBuffer completed=job.partial.getFirst().step();
                    if(completed==null)return Optional.empty();
                    job.partial.removeFirst().close();
                    job.staged.add(section(packed,completed));
                }else job.staged.add(upload(packed));
            }
            jobs.remove(part);
            return Optional.of(job.staged);
        } catch (RuntimeException failure) {
            jobs.remove(part);
            job.discard();
            System.getLogger("AsyncRail").log(System.Logger.Level.WARNING, "Using RTMU fallback", failure);
            fallback.add(part);
            return null;
        }
    }

    private static final Set<Object> fallback = Collections.newSetFromMap(new WeakHashMap<>());
    public static boolean useOriginal(Object part) { return fallback.remove(part); }

    private static MeshCapture.Section upload(Packed packed) {
        return section(packed,buffer(packed));
    }

    private static MeshCapture.Section section(Packed packed,VertexBuffer vbo) {
        if(Geometry.extras && packed.eligible()) Regions.track(vbo,packed);
        return new MeshCapture.Section(packed.type,vbo,packed.elements==null?packed.state.vertexCount():packed.state.indexCount());
    }

    static VertexBuffer buffer(Packed packed) {
        long start = System.nanoTime();
        try {
            return uploadBuffer(packed);
        } finally {
            UploadBudget.charge(System.nanoTime()-start);
        }
    }

    private static VertexBuffer uploadBuffer(Packed packed) {
        try (ByteBufferBuilder storage = new ByteBufferBuilder(packed.bytes.length)) {
            MemoryUtil.memByteBuffer(storage.reserve(packed.bytes.length), packed.bytes.length).put(packed.bytes);
            VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
            try {
                vbo.bind();
                vbo.upload(new MeshData(storage.build(), packed.state));
                if(packed.elements!=null){
                    try(ByteBufferBuilder index=new ByteBufferBuilder(packed.elements.length)){
                        MemoryUtil.memByteBuffer(index.reserve(packed.elements.length),packed.elements.length).put(packed.elements);
                        vbo.uploadIndexBuffer(index.build());
                    }
                }
                return vbo;
            } catch (RuntimeException failure) {
                vbo.close();
                throw failure;
            } finally {
                VertexBuffer.unbind();
            }
        }
    }
}
