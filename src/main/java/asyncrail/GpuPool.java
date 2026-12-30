// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import java.util.*;
import java.util.function.*;
import static org.lwjgl.opengl.GL32C.*;

/** Context-thread-owned inventory. A retired object can be acquired only after its own fence signals. */
final class GpuPool<K> {
    record Block<K>(K key,int id,long bytes) {}
    private record Retired<K>(Block<K> block,long sync,int frame) {}
    private static final int MAX_OBJECTS=128,MAX_DEMAND=64;
    private static final class Demand {
        int last,misses,hits,failedUntil;
        double nanos;
    }
    private final long ceiling,initial,prewarmLimit;
    private final ToLongFunction<K> size;
    private final IntConsumer delete;
    private final Function<K,Integer> classIndex;
    private final IntFunction<K> classKey;
    private final Map<K,ArrayDeque<Block<K>>> bins=new HashMap<>();
    private final BitSet nonempty=new BitSet();
    private final LinkedHashMap<Integer,Block<K>> lru=new LinkedHashMap<>();
    private final Map<Integer,Integer> releasedAt=new HashMap<>();
    private final ArrayDeque<Retired<K>> retired=new ArrayDeque<>();
    private final LinkedHashMap<K,Demand> requests=new LinkedHashMap<>(16,.75f,true);
    private long bytes,target;
    private int frame,lastDemand,lastMiss,lastWarm;

    long hits,misses,allocations,preallocations,evictions;
    GpuPool(long ceiling,long initial,long prewarmLimit,ToLongFunction<K> size,IntConsumer delete,
            Function<K,Integer> classIndex,IntFunction<K> classKey) {
        this.ceiling=ceiling;
        this.initial=Math.min(initial,ceiling);
        this.target=this.initial;
        this.prewarmLimit=prewarmLimit;
        this.size=size;
        this.delete=delete;
        this.classIndex=classIndex;
        this.classKey=classKey;
    }

    boolean enabled(){return ceiling>0;}
    boolean eligible(K key){return enabled() && size.applyAsLong(key)>0 && size.applyAsLong(key)<=ceiling;}
    long bytes(){return bytes;}
    long target(){return target;}
    int pending(){return retired.size();}
    int free(){return lru.size();}
    String stats() {
        return String.format(java.util.Locale.ROOT,"free=%d pending=%d retained=%.2f MiB target=%.2f MiB cap=%.2f MiB hits=%d misses=%d allocations=%d preallocated=%d evicted=%d",
            free(),pending(),bytes/1048576.0,target/1048576.0,ceiling/1048576.0,hits,misses,allocations,preallocations,evictions);
    }

    private Demand demand(K key,boolean hit) {
        lastDemand=frame;
        Demand d=requests.get(key);
        if(d==null) {
            if(requests.size()>=MAX_DEMAND)requests.remove(requests.keySet().iterator().next());
            d=new Demand();
            requests.put(key,d);
        }
        if(frame-d.last>240){d.misses/=2;d.hits/=2;}
        d.last=frame;
        if(hit)d.hits=Math.min(64,d.hits+1);
        else {d.misses=Math.min(64,d.misses+1);lastMiss=frame;}
        long n=size.applyAsLong(key);
        // Fit at least one demand-sized object, and grow more slowly as capacity is reused.
        target=Math.min(ceiling,Math.max(Math.max(target,n),target+(hit?0:n/4)));
        return d;
    }

    Block<K> acquire(K key) {
        if(!eligible(key))return null;
        poll(8);
        K selected=key;
        if(classIndex!=null) {
            int first=classIndex.apply(key);
            int bin=nonempty.nextSetBit(first);
            // Allow the immediately larger size class, never an arbitrarily large substitution.
            if(bin>=0 && bin<=first+1)selected=classKey.apply(bin);
        }
        ArrayDeque<Block<K>> bucket=bins.get(selected);
        Block<K> found=bucket==null?null:bucket.peekFirst();
        if(found==null){misses++;demand(key,false);return null;}
        removeReady(found);
        bytes-=found.bytes;
        hits++;
        demand(key,true);
        return found;
    }

    void allocated(K key,long nanos) {
        allocations++;
        Demand d=requests.get(key);
        if(d!=null)d.nanos=d.nanos==0?nanos:.75*d.nanos+.25*nanos;
    }

    void failed(K key) {
        Demand d=requests.get(key);
        if(d!=null)d.failedUntil=frame+600;
    }

    boolean retire(Block<K> block) {
        if(!eligible(block.key) || !makeRoom(block.bytes))return false;
        long sync=glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);
        if(sync==0)return false;
        retired.addLast(new Retired<>(block,sync,frame));
        bytes+=block.bytes;
        return true;
    }

    private void addReady(Block<K> block) {
        bins.computeIfAbsent(block.key,ignored->new ArrayDeque<>()).addLast(block);
        if(classIndex!=null)nonempty.set(classIndex.apply(block.key));
        lru.put(block.id,block);
        releasedAt.put(block.id,frame);
    }

    private void removeReady(Block<K> block) {
        ArrayDeque<Block<K>> bucket=bins.get(block.key);
        if(bucket!=null){
            bucket.remove(block);
            if(bucket.isEmpty()){
                bins.remove(block.key);
                if(classIndex!=null)nonempty.clear(classIndex.apply(block.key));
            }
        }
        lru.remove(block.id);
        releasedAt.remove(block.id);
    }

    private void evict(Block<K> block) {
        removeReady(block);
        bytes-=block.bytes;
        delete.accept(block.id);
        evictions++;
    }

    private boolean makeRoom(long n) {
        if(n>target || n>ceiling)return false;
        for(int i=0;i<4 && !lru.isEmpty() &&
            (bytes+n>target || lru.size()+retired.size()>=MAX_OBJECTS);i++)
            evict(lru.values().iterator().next());
        return bytes+n<=target && lru.size()+retired.size()<MAX_OBJECTS;
    }

    private void poll(int budget) {
        int count=Math.min(budget,retired.size());
        for(int i=0;i<count;i++) {
            Retired<K> item=retired.removeFirst();
            int status=glClientWaitSync(item.sync,GL_SYNC_FLUSH_COMMANDS_BIT,0);
            if(status==GL_TIMEOUT_EXPIRED && frame-item.frame<=600){
                retired.addLast(item);
                continue;
            }
            glDeleteSync(item.sync);
            if(status==GL_ALREADY_SIGNALED || status==GL_CONDITION_SATISFIED)
                addReady(item.block);
            else {bytes-=item.block.bytes;delete.accept(item.block.id);evictions++;}
        }
    }

    void tick() {
        frame++;
        poll(8);
        if((frame&31)==0) {
            if(frame-lastMiss>120 && (frame-lastDemand>120 || bytes<target/2))target=Math.max(initial,target-target/8);
            requests.entrySet().removeIf(e->frame-e.getValue().last>600);
            // Retired objects are not reused before signal, even when budget has shrunk.
            for(int i=0;i<8 && !lru.isEmpty();i++) {
                Block<K> oldest=lru.values().iterator().next();
                if(bytes<=target && frame-releasedAt.get(oldest.id)<=600)break;
                evict(oldest);
            }
            for(int i=0;i<8 && bytes>target && !retired.isEmpty();i++) {
                Retired<K> item=retired.removeFirst();
                glDeleteSync(item.sync);
                bytes-=item.block.bytes;
                delete.accept(item.block.id);
                evictions++;
            }
        }
    }

    record Warm<K>(K key,double score) {}
    Warm<K> candidate(long spareNanos) {
        if(!enabled() || frame-lastWarm<8 || spareNanos<=0)return null;
        Warm<K> best=null;
        for(var item:requests.entrySet()){
            K key=item.getKey();
            Demand d=item.getValue();
            long n=size.applyAsLong(key);
            if(n>prewarmLimit || frame<d.failedUntil || frame-d.last>180 || d.misses<2 || d.nanos<=0 || d.nanos>spareNanos*.5
                || n>target-bytes || lru.size()+retired.size()>=MAX_OBJECTS)continue;
            int stock=bins.containsKey(key)?bins.get(key).size():0;
            for(var pending:retired)if(pending.block.key.equals(key))stock++;
            int want=Math.min(3,1+d.misses/4);
            if(stock>=want)continue;
            double score=(double)(d.misses-stock)/(1+d.nanos/100_000);
            if(best==null || score>best.score)best=new Warm<>(key,score);
        }
        return best;
    }

    void warm(Warm<K> candidate,Function<K,Integer> allocate) {
        K key=candidate.key;
        long n=size.applyAsLong(key);
        if(!makeRoom(n))return;
        lastWarm=frame;
        long start=System.nanoTime();
        int id=allocate.apply(key);
        long cost=System.nanoTime()-start;
        UploadBudget.charge(cost);
        if(id<=0){failed(key);return;}
        Block<K> block=new Block<>(key,id,n);
        preallocations++;
        allocated(key,cost);
        if(!retire(block))delete.accept(id);
    }

    void clear() {
        for(var item:retired){glDeleteSync(item.sync);delete.accept(item.block.id);}
        for(var block:lru.values())delete.accept(block.id);
        abandon();
    }

    // A destroyed context owns these names. Never delete them in a different context.
    void abandon() {
        retired.clear();lru.clear();releasedAt.clear();bins.clear();nonempty.clear();requests.clear();
        bytes=0;target=initial;lastDemand=frame;lastMiss=frame;lastWarm=frame;
    }
}
