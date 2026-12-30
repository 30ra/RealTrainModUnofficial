// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import asyncrail.mixin.ZipLookup;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import java.util.zip.ZipEntry;

public final class Images {
    private record Key(Path path,String name) {}
    private static final class Ready {
        final byte[] bytes;
        final NativeImage image;
        final int created;
        final TextureTransfers.Prepared transfer;
        int lastDemand;
        Ready(byte[] bytes,NativeImage image,int created,TextureTransfers.Prepared transfer) {
            this.bytes=bytes;this.image=image;this.created=created;this.transfer=transfer;lastDemand=created;
        }
        void close() {
            image.close();
            if(transfer!=null)transfer.close();
        }
    }
    private static final int COMPRESSED_LIMIT=16*1024*1024;
    private static final long IMAGE_CAP=80L<<20;
    private static long decoding;
    private static final ThreadLocal<byte[]> compareBuffer=ThreadLocal.withInitial(()->new byte[64*1024]);
    private static long memory(NativeImage image) {
        return (long)image.getWidth()*image.getHeight()*4;
    }
    private static final Map<Key,Ready> ready = new LinkedHashMap<>();
    private static final boolean disabled = Boolean.getBoolean("asyncrail.disableImages");
    private static volatile long epoch;
    private static int frame;
    static long generation() { return epoch; }

    private record Candidate(String name,ZipEntry entry,long pixels) {}

    private static long pngPixels(byte[] headerBytes) {
        if(headerBytes.length<24)return 0;
        ByteBuffer header=ByteBuffer.wrap(headerBytes);
        if(header.getLong()!=0x89504e470d0a1a0aL || header.getInt()!=13 || header.getInt()!=0x49484452)return 0;
        int width=header.getInt(),height=header.getInt();
        long pixels=(long)width*height;
        return width>0 && height>0 && pixels<=16777216 ? pixels : 0;
    }

    static void prepare(Path path, Set<String> names, long generation) {
        if(disabled || names.isEmpty() || !Files.isRegularFile(path))return;
        try(ZipFile zip=new ZipFile(path.toFile())) {
            List<Candidate> candidates=new ArrayList<>();
            for(String name:names) {
                synchronized(ready) {
                    if(generation!=epoch || ready.size()>=4)return;
                    if(ready.containsKey(new Key(path,name)))continue;
                }
                ZipEntry entry=ZipLookup.find(zip,name);
                if(entry==null || entry.getSize()<24 || entry.getSize()>COMPRESSED_LIMIT)continue;
                try(InputStream stream=zip.getInputStream(entry)) {
                    long pixels=pngPixels(stream.readNBytes(24));
                    if(pixels>0)candidates.add(new Candidate(name,entry,pixels));
                }
            }
            candidates.sort(Comparator.comparingLong(Candidate::pixels).reversed());
            for(Candidate candidate:candidates) {
                synchronized(ready) {
                    if(generation!=epoch || ready.size()>=4)return;
                    if(ready.containsKey(new Key(path,candidate.name)))continue;
                }
                int length=(int)candidate.entry.getSize();
                try(InputStream stream=zip.getInputStream(candidate.entry)) {
                    byte[] bytes=stream.readNBytes(length+1);
                    if(bytes.length==length)decode(path,candidate.name,bytes,generation);
                }
            }
        } catch(IOException | RuntimeException ignored) {
            // The original resolver owns missing and cross-pack resources.
        }
    }

    static NativeImage decodeNative(byte[] bytes) throws IOException {
        ByteBuffer input=org.lwjgl.system.MemoryUtil.memAlloc(bytes.length);
        try {
            input.put(bytes).flip();
            return NativeImage.read(input);
        } finally {
            org.lwjgl.system.MemoryUtil.memFree(input);
        }
    }

    static void decode(Path path,String name,byte[] bytes,long generation) {
        if (disabled || generation != epoch || bytes == null || bytes.length<24) return;
        long bytesNeeded=pngPixels(bytes)*4;
        if(bytesNeeded==0 || bytes.length>COMPRESSED_LIMIT)return;
        synchronized(ready) {
            long used=ready.values().stream().mapToLong(v->memory(v.image)).sum();
            if(generation!=epoch || ready.size()>=4 || used+decoding+bytesNeeded>IMAGE_CAP)return;
            decoding+=bytesNeeded;
        }
        try {
            NativeImage image = decodeNative(bytes);
            TextureTransfers.Prepared transfer=null;
            try {transfer=TextureTransfers.prepare(image);}
            catch(RuntimeException | Error error){image.close();throw error;}
            synchronized (ready) {
                Ready candidate=new Ready(bytes,image,frame,transfer);
                if (generation!=epoch || ready.size()>=4 ||
                    ready.putIfAbsent(new Key(path,name),candidate)!=null) candidate.close();
            }
        } catch (IOException | RuntimeException ignored) {
            // Let the original decoder handle unsupported input.

        } finally {
            synchronized(ready){decoding-=bytesNeeded;}
        }
    }

    public static InputStream open(Path path,String name) {
        synchronized (ready) {
            var value=ready.get(new Key(path,name));
            return value==null ? null : new ByteArrayInputStream(value.bytes);
        }
    }

    public static NativeImage consume(InputStream input) throws IOException {
        if (input instanceof ByteArrayInputStream stream && stream.available()<=COMPRESSED_LIMIT) {
            synchronized (ready) {
                int length=stream.available();
                List<Ready> matches=new ArrayList<>();
                for(Ready candidate:ready.values())if(candidate.bytes.length==length)matches.add(candidate);
                if(!matches.isEmpty()) {
                    stream.mark(length);
                    byte[] scratch=compareBuffer.get();
                    for(int offset=0;offset<length && !matches.isEmpty();) {
                        int count=stream.read(scratch,0,Math.min(scratch.length,length-offset));
                        if(count<=0){matches.clear();break;}
                        final int start=offset;
                        matches.removeIf(candidate->Arrays.mismatch(scratch,0,count,candidate.bytes,start,start+count)>=0);
                        offset+=count;
                    }
                    stream.reset();
                    if(!matches.isEmpty()) {
                        Ready candidate=matches.getFirst();
                        ready.values().remove(candidate);
                        TextureTransfers.offer(candidate.image,candidate.transfer);
                        stream.close();
                        return candidate.image;
                    }
                }
            }
        }
        return NativeImage.read(input);
    }

    static boolean pending(Path path,Set<String> names) {
        if(!TextureTransfers.context())return false;
        synchronized(ready) {
            boolean waiting=false;
            for(String name:names) {
                Ready item=ready.get(new Key(path,name));
                if(item!=null) {
                    item.lastDemand=frame;
                    if(item.transfer!=null && item.transfer.pending())waiting=true;
                }
            }
            return waiting;
        }
    }

    static boolean hasPending() {
        synchronized(ready) {
            return ready.values().stream().anyMatch(item->item.transfer!=null && item.transfer.pending());
        }
    }

    static void tick() {
        synchronized (ready) {
            frame++;
            ready.values().removeIf(value -> {
                if(frame-value.lastDemand<=120 && frame-value.created<=3600)return false;
                value.close();
                return true;
            });
            if(TextureTransfers.context() && UploadBudget.available() && (Packing.idle() || (frame&1)==0)) {
                List<Ready> waiting=ready.values().stream().filter(item->item.transfer!=null && item.transfer.pending()).toList();
                if(!waiting.isEmpty())waiting.get(Math.floorMod(frame/2,waiting.size())).transfer.step();
            }
        }
        TextureTransfers.tick();
    }

    static void reset() {
        synchronized (ready) {
            epoch++;
            ready.values().forEach(Ready::close);
            ready.clear();
        }
        TextureTransfers.reset();
    }
}
