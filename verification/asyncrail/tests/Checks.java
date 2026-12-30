// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import asyncrail.mixin.PartView;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader;
import jp.ngt.ngtlib.renderer.GLRecorder;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;

public class Checks {
    static void check(boolean test){if(!test)throw new AssertionError();}
    static void budget() {
        UploadBudget.begin(1_000_000_000L);
        check(UploadBudget.available() && UploadBudget.modelAvailable());
        UploadBudget.chargeModel(2_000_000L);
        check(UploadBudget.available() && !UploadBudget.modelAvailable());
        UploadBudget.charge(2_000_000L);
        check(!UploadBudget.available());
        UploadBudget.begin(1_016_000_000L);
        UploadBudget.charge(1_000_000L);
        check(UploadBudget.available());
        UploadBudget.begin(1_050_000_000L);
        UploadBudget.charge(1_000_000L);
        check(!UploadBudget.available() && UploadBudget.patience()==12);
        UploadBudget.begin(1_066_000_000L);
        var size=new TransferSize();
        int initial=size.bytes();
        size.measured(initial,10_000);
        int fast=size.bytes();
        check(fast>initial && fast<=TransferSize.MAX);
        UploadBudget.begin(1_110_000_000L);
        UploadBudget.charge(700_000L);
        size.measured(fast,8_000_000L);
        check(size.bytes()<fast && size.bytes()>=TransferSize.MIN);
        UploadBudget.begin(1_126_000_000L);
        System.out.println("Frame budget: independent model admission, measured upload and slow-frame adaptation OK");
        check(UploadBudget.remainingBytes()==1024*1024);
        UploadBudget.chargeBytes(1024*1024);
        UploadBudget.charge(1);
        check(!UploadBudget.available());
        UploadBudget.begin(1_160_000_000L);
        check(UploadBudget.remainingBytes()==512*1024);
        UploadBudget.begin(1_176_000_000L);
        System.out.println("Adaptive chunk size: fast growth, slow reduction, bounded sizes and frame byte limit OK");
    }
    static void poolClasses() {
        int last=0;
        for(int bin=0;bin<BufferClasses.COUNT;bin++){
            int size=BufferClasses.capacity(bin);
            check(size>last && BufferClasses.bin(size)==bin);
            if(bin>0)check(BufferClasses.bin(last+1)==bin);
            last=size;
        }
        Random random=new Random(42);
        for(int i=0;i<20000;i++){
            int n=1+random.nextInt(last);
            int bin=BufferClasses.bin(n);
            check(bin>=0 && BufferClasses.capacity(bin)>=n);
            check(bin==0 || BufferClasses.capacity(bin-1)<n);
        }
        check(BufferClasses.bin(last+1)==-1);
        long now=2_000_000_000L;
        for(int i=0;i<5;i++)UploadBudget.begin(now+i*10_000_000L);
        check(UploadBudget.spareForPrewarm()>0);
        UploadBudget.charge(1);
        check(UploadBudget.spareForPrewarm()==0);
        UploadBudget.begin(now+90_000_000L);
        check(UploadBudget.spareForPrewarm()==0);
        UploadBudget.begin(now+106_000_000L);
        System.out.println("Pool size classes: 48 bins, 20,000 boundary/random checks and idle admission OK");
    }

    static void images() throws Exception {
        var out=new java.io.ByteArrayOutputStream();
        var png=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        png.setRGB(1,0,0x8088aaee);
        javax.imageio.ImageIO.write(png,"png",out);
        byte[] bytes=out.toByteArray();
        var path=java.nio.file.Path.of("test.zip");
        try(var zip=new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(path))){
            zip.putNextEntry(new java.util.zip.ZipEntry("image.png"));
            zip.write(bytes);
        }
        long epoch=Images.generation();
        CompletableFuture.runAsync(()->Images.prepare(path,Set.of("image.png"),epoch)).get();
        check(Images.open(path,"image.png")!=null);
        try(var actual=Images.consume(Images.open(path,"image.png"));
                var expected=com.mojang.blaze3d.platform.NativeImage.read(bytes)){
            check(Arrays.equals(actual.getPixelsRGBA(),expected.getPixelsRGBA()));
        }
        check(Images.open(path,"image.png")==null);
        Images.reset();
        Images.decode(path,"image.png",bytes,epoch);
        check(Images.open(path,"image.png")==null);
        System.out.println("Worker PNG zip decode, pixel comparison, ownership and stale generation OK");
    }
    static void lighting(){
        Lights.clear();Lights.tick();
        int[] count=new int[30];
        for(int i=0;i<120;i++)count[Lights.phase(i,1,i*30,30)]++;
        for(int n:count)check(n==4);
        for(int i=1;i<600;i++){
            Lights.tick();
            for(int j=0;j<120;j++)if(j%30==i%30)Lights.checked(j,1);
        }
        check(Lights.phase(999,1,-1,17)==16);
        GLRecorder rec=new GLRecorder();
        rec.sampledBrightness(42,-1.7,0.25,6.1);
        rec.sampledBrightness(42,-1.4,0.74,6.5);
        rec.sampledBrightness(42,-1.4,0.75,6.5);
        rec.sampledBrightness(42,-0.9,0.75,6.5);
        int[] calls={0};
        check(!Lights.resample(rec,(a,b,c)->{calls[0]++;return 42;}));
        check(calls[0]==3);
        check(Lights.resample(rec,(a,b,c)->19));
        check(!Lights.resample(rec,(a,b,c)->19));
        System.out.println("Lighting: 120 cores/30 phases, max 4, negative positions, Y threshold and brightness changes OK");
    }
    static class Part implements PartView {
        GLRecorder rec=new GLRecorder();
        public boolean asyncrailDirty(){return false;}
        public boolean asyncrailStale(){return false;}
        public GLRecorder asyncrailRecorder(){return rec;}
        public List<?> asyncrailMesh(){return null;}
        public MqoModelLoader.MqoModel asyncrailModel(){return null;}
    }
    @SuppressWarnings("unchecked")
    static void pending()throws Exception{
        var f=Packing.class.getDeclaredField("jobs");f.setAccessible(true);
        var jobs=(Map<Object,Packing.Job>)f.get(null);
        var old=new CompletableFuture<List<Packing.Packed>>();
        var part=new Part();
        var job=new Packing.Job(part.rec,2,3,0,old);
        jobs.put(part,job);
        Packing.afterLight(part,false,false);
        check(Packing.poll(part,2,3).isEmpty() && jobs.size()==1);
        Packing.afterLight(part,true,false);
        check(Packing.poll(part,2,3)==null && Packing.useOriginal(part));
        var done=CompletableFuture.completedFuture(List.<Packing.Packed>of());
        jobs.put(part,new Packing.Job(part.rec,2,3,0,done));
        old.complete(List.of());
        check(Packing.poll(part,2,3).isPresent());
        for(int i=0;i<4;i++){
            jobs.put(part,new Packing.Job(part.rec,2,3,0,done));
            if(i==0)Packing.afterLight(part,false,true);
            if(i==1)part.rec=new GLRecorder();
            check(Packing.poll(part,i==2?4:2,i==3?6:3)==null && Packing.useOriginal(part));
        }
        jobs.put(part,new Packing.Job(part.rec,2,3,0,done));
        Packing.modelsChanged();
        check(Packing.poll(part,2,3)==null && Packing.useOriginal(part));
        jobs.put(part,job);Packing.clear();check(jobs.isEmpty() && !Packing.useOriginal(part));
        var room=new Admission();
        for(int i=0;i<UploadBudget.patience();i++)check(room.postpone("x",i,true));
        check(!room.postpone("x",UploadBudget.patience(),true));check(!room.postpone("x",4,false));
        check(Lookahead.value(.95,50,120000)>0 && Lookahead.value(-1,50,120000)<0 && Lookahead.value(1,33,900000)<0);
        System.out.println("Pending unchanged, relight, stale script, late completion, recorder/light/overlay change, reset and admission OK");
    }
    static void preparation()throws Exception{
        Assets.reset();
        var started=new CountDownLatch(1);
        var go=new CountDownLatch(1);
        var done=new CountDownLatch(1);
        var count=new java.util.concurrent.atomic.AtomicInteger();
        var sample=new Parsed("Metasequoia Document");
        Assets.speculate("a",()->{
            started.countDown();
            try {go.await(2,TimeUnit.SECONDS);}catch(InterruptedException interrupted){throw new AssertionError();}
            count.incrementAndGet();done.countDown();return sample;
        });
        check(started.await(2,TimeUnit.SECONDS));
        Assets.speculate("b",()->{count.addAndGet(10);return sample;});
        Assets.reset();go.countDown();
        check(done.await(2,TimeUnit.SECONDS));
        check(Assets.take("a")==null && Assets.take("b")==null);
        var field=Assets.class.getDeclaredField("jobs");
        field.setAccessible(true);
        var jobs=(Map<?,?>)field.get(null);
        Assets.speculate("a",()->sample);
        ((CompletableFuture<?>)jobs.get("a")).get(2,TimeUnit.SECONDS);
        check(count.get()==1 && Assets.take("a").equals(sample.text) && Assets.currentModel()==sample);
        Assets.finish();check(Assets.currentModel()==null);
        Assets.speculate("a",()->sample);
        ((CompletableFuture<?>)jobs.get("a")).get(2,TimeUnit.SECONDS);
        for(int i=0;i<150;i++)Assets.tick();
        check(jobs.isEmpty());
        System.out.println("Prefetch admission, reuse, invalidation during IO and expiry OK");
    }
    static void geometry(){
        for(int count:new int[]{6,65532,65538,196608}){
            var s=new Geometry.Indices(count);
            for(int i=0;i<count;i+=6)check(Arrays.equals(s.compress(new int[]{5,3,8,5,8,1}),new int[]{5,3,8,1}));
            var bytes=Geometry.nativeView(s.finish());
            for(int i=0;i<count;i+=6)for(int j:new int[]{0,1,2,0,2,3}){
                int ix=s.type==VertexFormat.IndexType.SHORT?Short.toUnsignedInt(bytes.getShort()):bytes.getInt();
                check(ix==i/6*4+j);
            }
        }
        var mixed=new Geometry.Indices(9);
        check(Arrays.equals(mixed.compress(new int[]{0,1,2,4,5,6,4,6,7}),new int[]{0,1,2,4,5,6,7}));
        mixed.finish();
        var rectangle=Geometry.nativeView(new byte[432]);
        int[] xx={0,1,1,0,1,0,1,2,2,1,2,1}, yy={0,0,1,0,1,1,0,0,1,0,1,1};
        for(int i=0;i<12;i++){
            int j=i*36;
            rectangle.putFloat(j,xx[i]).putFloat(j+4,yy[i]).putFloat(j+16,xx[i]).putFloat(j+20,yy[i]);
        }
        var state=new MeshData.DrawState(DefaultVertexFormat.NEW_ENTITY,12,12,VertexFormat.Mode.TRIANGLES,VertexFormat.IndexType.SHORT);
        var a=Regions.intern(new Packing.Packed(null,state,rectangle.array()));
        var b=Regions.intern(new Packing.Packed(null,state,rectangle.array().clone()));
        check(a==b);
        var joined=Regions.combine(List.of(a,b),864);
        check(Arrays.equals(joined,0,432,joined,432,864));
        System.out.println("16/32-bit indices, mixed topology, sharing and page order OK");
    }
    static void partition(){
        int[] counts={30,30,30,30,30};
        int[] ages={0,30,30,30,30};
        Object a=new Object(),b=new Object();
        var x=new Object[]{a,a,null,b,b};
        var spans=Partition.solve(counts,x,ages,true,true);
        check(spans.size()==3 && spans.getFirst().end()==2 && spans.getLast().first()==3);
        check(spans.getFirst().instance() && !spans.get(1).instance());
        check(Partition.solve(counts,x,ages,false,false).size()==5);
        check(Partition.solve(counts,x,new int[5],true,true).size()==5);
        var r=new Random(67);
        for(int iter=0;iter<5000;iter++){
            int n=1+r.nextInt(128);int[] size=new int[n],age=new int[n];Object[] shape=new Object[n];
            for(int i=0;i<n;i++){size[i]=r.nextInt(30000)+1;age[i]=r.nextInt(90);shape[i]=r.nextInt(4)==0?null:r.nextBoolean()?a:b;}
            int next=0;
            for(var s:Partition.solve(size,shape,age,true,true)){
                check(s.first()==next && s.end()>next && s.end()-next<=16);
                if(s.end()-s.first()>1){
                    int total=0;
                    for(int i=next;i<s.end();i++){
                        total+=size[i];check(shape[i]!=null);
                        if(i>next)check(age[i]>=3);
                        if(s.instance())check(shape[i]==shape[next]);
                    }
                    check(s.instance() || total<=65535);
                }
                next=s.end();
            }
            check(next==n);
        }
        System.out.println("5000 partition trials: continuous order, missing/dirty boundary, vertex/instance caps and fallback OK");
    }
    static void patterns(){
        for(int n=1;n<=512;n++){
            Map<Integer,String> decisions=new HashMap<>();
            for(int i=0;i<n;i++){
                int phase=Patterns.phase(Patterns.GIRDER,n,i);
                String cls=i==0?"start":i==n-1?"end":i==n/2?"center":n%2==0 && i==n/2-1?"pre":
                    "m"+((i>n/2?n-1-i:i)%6);
                check(decisions.computeIfAbsent(phase,k->cls).equals(cls));
                check(Patterns.phase(Patterns.PLATFORM,n,i)==i%10);
            }
        }
        check(Patterns.phase("unknown",12,4)==-1);
        check(!Patterns.empty(null));
        System.out.println("Selector classes: lengths 1-512, odd/even, mirrored, endpoints, unknown fallback OK");
    }
    public static void main(String[] args)throws Exception{
        budget();
        poolClasses();
        images();
        RenderSystem.initRenderThread();
        lighting();pending();preparation();geometry();partition();patterns();
    }
}
