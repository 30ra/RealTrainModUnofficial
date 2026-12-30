// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import asyncrail.mixin.ZipLookup;
import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader;
import com.portofino.realtrainmodunofficial.rail.RailPackLoader;
import net.minecraft.resources.ResourceLocation;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

public final class Signs {
    private record Key(Path path, String name) {}
    private record Ready(Key key, byte[] bytes) {}
    private static final Executor IO = AsyncRail.worker("RTMU sign textures", 4);
    private static final Map<Key, CompletableFuture<byte[]>> jobs = new LinkedHashMap<>();
    private static final Set<Key> visited = new HashSet<>();
    private static final ThreadLocal<Ready> current = new ThreadLocal<>();
    private static final boolean disabled = Boolean.getBoolean("asyncrail.disableModels");

    public static ResourceLocation resolve(String pack, String name) {
        if (disabled || !name.toLowerCase(Locale.ROOT).endsWith(".png"))
            return MqoModelLoader.resolvePackTexture(pack, name);
        Path path = RailPackLoader.resolvePackPath(pack);
        if (path == null) return MqoModelLoader.resolvePackTexture(pack, name);
        Key key = new Key(path, name);
        synchronized (jobs) {
            if (!visited.contains(key) && visited.size() < 4096) {
                var job = jobs.get(key);
                if (job != null) {
                    if (!job.isDone() || !UploadBudget.available() || Images.pending(path,Set.of(name))) return null;
                    jobs.remove(key);
                    if (!job.isCompletedExceptionally()) current.set(new Ready(key, job.getNow(null)));
                } else if (jobs.size() < 4 && Files.isRegularFile(path)) {
                    try {
                        long epoch = Images.generation();
                        jobs.put(key, CompletableFuture.supplyAsync(() -> {
                            byte[] bytes = read(key);
                            Images.decode(path,name,bytes,epoch);
                            return bytes;
                        }, IO));
                        return null;
                    } catch (RejectedExecutionException busy) {
                        // Use the normal resolver below.
                    }
                }
                visited.add(key);
            }
        }
        try {
            return MqoModelLoader.resolvePackTexture(pack, name);
        } finally {
            current.remove();
        }
    }

    private static byte[] read(Key key) {
        try (ZipFile zip = new ZipFile(key.path.toFile())) {
            ZipEntry entry = ZipLookup.find(zip, key.name);
            if (entry == null || entry.getSize() < 0 || entry.getSize() > 16777216) return null;
            try (InputStream stream = zip.getInputStream(entry)) {
                byte[] bytes = stream.readNBytes((int) entry.getSize() + 1);
                return bytes.length == entry.getSize() ? bytes : null;
            }
        } catch (IOException failure) {
            return null;
        }
    }

    public static InputStream prepared(Path path, String name) {
        Ready ready = current.get();
        if (ready == null || ready.bytes == null || !ready.key.path.equals(path) || !ready.key.name.equals(name))
            return null;
        return new ByteArrayInputStream(ready.bytes);
    }

    public static void releaseUnused() {
        synchronized (jobs) { jobs.values().removeIf(CompletableFuture::isDone); }
    }

    public static void reset() {
        synchronized (jobs) {
            jobs.clear();
            visited.clear();
        }
    }
}
