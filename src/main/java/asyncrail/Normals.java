// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import java.util.*;
import java.lang.invoke.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

public final class Normals {
    private static final Executor CPU = AsyncRail.worker("RTMU normals", 3);
    private static final Map<Object, CompletableFuture<Geometry>> pending = new HashMap<>();
    private static final Map<Object,Integer> lastDemand=new HashMap<>();
    private static int frame;
    private static final ThreadLocal<Request> active = new ThreadLocal<>();
    private static final boolean disabled = Boolean.getBoolean("asyncrail.disableNormals");

    private record Geometry(Parsed parsed, Map<?,?> groups, List<?> names, List<?> paths, boolean smooth, Map<Object,Object> batches) {}
    private static final class Request {
        final Object key;
        final Faces faces = new Faces();
        boolean recording;
        Geometry ready;
        boolean failed;
        boolean deferred;
        boolean restored;
        Request(Object key) { this.key = key; }
    }

    // Each retry owns the same model definition until the render call returns.
    static synchronized boolean waiting(Object key) {
        if (disabled) return false;
        Request request = new Request(key);
        active.set(request);
        var job = pending.get(key);
        if (job == null) return false;
        if (!job.isDone()){
            lastDemand.put(key,frame);
            return true;
        }
        lastDemand.remove(key);
        pending.remove(key);
        request.failed = job.isCompletedExceptionally();
        if (!request.failed) request.ready = job.getNow(null);
        return false;
    }

    static Faces recording() {
        Request request = active.get();
        return request != null && request.recording ? request.faces : null;
    }
    static void replay(Parsed parsed, jp.ngt.ngtlib.renderer.model.MqoReader.Handler handler) {
        Request request = active.get();
        if (request == null || request.failed || !parsed.hasEvents()) {
            parsed.replay(handler);
            return;
        }
        request.recording = true;
        try { parsed.replay(handler); }
        finally { request.recording = false; }
    }

    static boolean failed() {
        Request request = active.get();
        return request != null && request.failed;
    }

    static Parsed prepared() {
        Request request = active.get();
        return request == null || request.ready == null ? null : request.ready.parsed;
    }

    public static synchronized boolean transfer(Map<Object,Object> groups, List<Object> names, List<Object> paths,
                                                boolean smooth, BiConsumer<Collection<?>,Boolean> calculate, MethodHandles.Lookup access) {
        Request request = active.get();
        if (request == null || request.failed) return false;
        if (request.ready != null) {
            Geometry g = request.ready;
            groups.putAll(g.groups);
            names.addAll(g.names);
            paths.addAll(g.paths);
            request.restored = g.smooth == smooth;
            return false;
        }
        Parsed parsed = Assets.currentModel();
        if (parsed == null || groups.isEmpty() || pending.size() >= 3) {
            request.faces.build();
            return false;
        }
        // Cancel bake before any builder is published. The worker exclusively owns these lists.
        Geometry geometry = new Geometry(parsed, groups, names, paths, smooth, new IdentityHashMap<>());
        try {
            pending.put(request.key, CompletableFuture.supplyAsync(() -> {
                request.faces.build();
                calculate.accept(groups.values(), smooth);
                if (!Boolean.getBoolean("asyncrail.disableBatchBake"))
                    bakeBatches(access,geometry);
                return geometry;
            }, CPU));
            lastDemand.put(request.key,frame);
            request.deferred = true;
            return true;
        } catch (RejectedExecutionException busy) {
            request.faces.build();
            return false;
        }
    }

    private static void bakeBatches(MethodHandles.Lookup access,Geometry geometry) {
        try {
            var owner=access.lookupClass();
            var builder=Class.forName(owner.getName()+"$BatchBuilder",false,owner.getClassLoader());
            var batch=Class.forName(owner.getName()+"$Batch",false,owner.getClassLoader());
            var positions=access.findGetter(builder,"positions",List.class);
            var bake=access.findVirtual(builder,"bake",MethodType.methodType(batch));
            for (Object item:geometry.groups.values()) {
                if (!((List<?>)positions.invoke(item)).isEmpty())
                    geometry.batches.put(item,bake.invoke(item));
            }
        } catch (Error | RuntimeException error) {
            throw error;
        } catch (Throwable error) {
            throw new IllegalStateException(error);
        }
    }

    public static Object baked(Object builder) {
        Request request=active.get();
        return request!=null && request.restored ? request.ready.batches.get(builder) : null;
    }

    public static boolean restored() {
        Request request = active.get();
        return request != null && request.restored;
    }
    public static boolean deferred() {
        Request request = active.get();
        return request != null && request.deferred;
    }
    static void finish() { active.remove(); }
    static synchronized boolean tick() {
        frame++;
        if(Features.cache && (frame&15)==0) {
            pending.entrySet().removeIf(e->e.getValue().isDone() && frame-lastDemand.getOrDefault(e.getKey(),frame)>120);
            lastDemand.keySet().retainAll(pending.keySet());
        }
        return pending.isEmpty();
    }
    static synchronized void releaseUnused() {
        if(!Features.cache){
            pending.values().removeIf(CompletableFuture::isDone);
            lastDemand.keySet().retainAll(pending.keySet());
        }
    }
    static synchronized void reset() {
        pending.values().forEach(f->f.cancel(false));
        pending.clear();
        lastDemand.clear();
    }
}
