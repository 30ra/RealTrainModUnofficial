// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import com.mojang.blaze3d.systems.RenderSystem;
import com.portofino.realtrainmodunofficial.rail.RailPackLoader;
import jp.ngt.ngtlib.renderer.model.MqoReader;
import java.lang.invoke.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

public final class Assets {
    private static final Executor IO = AsyncRail.worker("RTMU model preparation", 5);
    private static final Map<Object, CompletableFuture<Parsed>> jobs = new LinkedHashMap<>();
    private static final Admission admission = new Admission();
    private static final Map<Object,Integer> touched=new HashMap<>();
    private static int frame;
    private static Object speculative;
    private static final ThreadLocal<Parsed> current = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> retryable = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> loading = new ThreadLocal<>();

    // Only world render calls that retry a missing model next frame can defer.
    public static <T> T rendering(java.util.function.Supplier<T> supplier) {
        retryable.set(true);
        long start = System.nanoTime();
        try {
            return supplier.get();
        } finally {
            if (Boolean.TRUE.equals(loading.get())) UploadBudget.chargeModel(System.nanoTime()-start);
            loading.remove();
            retryable.remove();
            Normals.finish();
        }
    }

    private static final boolean disabled = Boolean.getBoolean("asyncrail.disableModels");

    // The lookup originates in the transformed loader, keeping its private resource record
    // and pack resolution rules inside RTMU. Only immutable resource descriptors cross threads.
    public static boolean defer(MethodHandles.Lookup lookup, String pack, String file, Object definition, Map<String,String> overrides) {
        if (disabled || retryable.get() == null || file == null || !RenderSystem.isOnRenderThread()) return false;
        retryable.remove();
        String lower = file.toLowerCase(Locale.ROOT);
        boolean compressed = lower.endsWith(".mqoz");
        if (!compressed && !lower.endsWith(".mqo")) return false;
        // Defer before removing a completed normal job or taking its parsed input.
        if (!UploadBudget.modelAvailable()) return true;
        loading.set(true);
        try {
            Class<?> loader = lookup.lookupClass();
            Class<?> resource = Class.forName(loader.getName() + "$ResourceSearchResult", false, loader.getClassLoader());
            Path path = RailPackLoader.resolvePackPath(pack);
            if (path == null) return false;
            Object key = lookup.findStatic(loader, "findResource", MethodType.methodType(resource, String.class, Path.class))
                .invoke(file, path);
            if (key == null) return false;
            if (Normals.waiting(List.of(key, definition))) return true;
            if (Normals.failed() || Normals.prepared() != null) return false;
            synchronized (jobs) {
                var existing = jobs.get(key);
                if (existing != null) {
                    touched.put(key,frame);
                    if(key.equals(speculative))speculative=null;
                    if(!existing.isDone() || !UploadBudget.available())return true;
                    if(!existing.isCompletedExceptionally()) {
                        Parsed model=existing.getNow(null);
                        if(model!=null && Images.pending(path,model.textures))return true;
                    }
                    return false;
                }
                if (admission.postpone(key,frame,jobs.size()>=5))return true;
                if (jobs.size() >= 5) {
                    return false;
                }
                MethodHandle read = lookup.findStatic(loader, compressed ? "readCompressedMqo" : "readText",
                    MethodType.methodType(String.class, resource));
                long epoch = Images.generation();
                Map<String,String> textures=overrides==null?Map.of():new HashMap<>(overrides);
                jobs.put(key, CompletableFuture.supplyAsync(() -> {
                    Parsed model = prepare(read,key);
                    if(model!=null) {
                        // Texture resolution still runs in RTMU. These are only candidates.
                        List<String> raw=new ArrayList<>(model.textures);
                        model.textures.clear();
                        for(String name:raw)model.addTexture(jp.ngt.ngtlib.renderer.model.LegacyTextureLayout.resolve(name,textures));
                        textures.values().forEach(model::addTexture);
                        raw.forEach(model::addTexture);
                        Images.prepare(path,model.textures,epoch);
                    }
                    return model;
                }, IO));
                touched.put(key,frame);
                return true;
            }
        } catch (Throwable failure) {
            if (failure instanceof Error error) throw error;
            return false;
        }
    }

    static void speculate(Object key,java.util.function.Supplier<Parsed> prepare){
        synchronized(jobs){
            if(!jobs.isEmpty() || disabled)return;
            try{
                jobs.put(key,CompletableFuture.supplyAsync(prepare,IO));
                speculative=key;
                touched.put(key,frame);
            }catch(RejectedExecutionException busy){ /* optional work */ }
        }
    }

    public static void tick(){
        boolean idle;
        Images.tick();
        boolean normalsIdle=Normals.tick();
        synchronized(jobs){
            frame++;
            if((frame&15)==0) {
                admission.expire(frame);
                jobs.entrySet().removeIf(e->{
                    if(!e.getValue().isDone())return false;
                    Object key=e.getKey();
                    if(key.equals(speculative) && (e.getValue().isCompletedExceptionally() || e.getValue().getNow(null)==null))
                        return true;
                    return Features.cache && frame-touched.getOrDefault(key,frame)>120;
                });
                touched.keySet().retainAll(jobs.keySet());
                if(!jobs.containsKey(speculative))speculative=null;
            }
            idle=jobs.isEmpty();
        }
        GpuPools.prewarm(idle && normalsIdle && Packing.idle() && !Images.hasPending());
        if(Features.prefetch && normalsIdle && !disabled && idle && (frame&15)==0 && Packing.idle()) Lookahead.scan();
    }
    static Parsed prepare(MethodHandle read, Object resource) {
        try {
            return new Parsed((String) read.invoke(resource));
        } catch (Throwable failure) {
            if (failure instanceof Error error) throw error;
            return null;
        }
    }

    public static String take(Object resource) {
        if (!RenderSystem.isOnRenderThread()) return null;
        current.remove();
        Parsed ready = Normals.prepared();
        if (ready != null) return ready.text;
        synchronized (jobs) {
            touched.remove(resource);
            if(resource.equals(speculative))speculative=null;
            var future = jobs.remove(resource);
            if (future == null || !future.isDone() || future.isCompletedExceptionally()) return null;
            Parsed parsed = future.getNow(null);
            if (parsed == null) return null;
            current.set(parsed);
            return parsed.text;
        }
    }

    public static void parse(String text, MqoReader.Handler handler) {
        if (Normals.prepared() != null) return;
        Parsed parsed = current.get();
        if (parsed != null && parsed.text == text) Normals.replay(parsed,handler);
        else MqoReader.read(text, handler);
    }

    static Parsed currentModel() { return current.get(); }
    public static void finish() { current.remove(); }
    public static void releaseUnused() {
        Normals.releaseUnused();
        if(!Features.cache)synchronized (jobs) { jobs.values().removeIf(CompletableFuture::isDone); }
    }
    public static void reset() {
        Images.reset();
        Normals.reset();
        synchronized (jobs) { jobs.values().forEach(f->f.cancel(false)); jobs.clear();touched.clear();admission.clear();speculative=null;Lookahead.reset(); }
        finish();
    }
}
