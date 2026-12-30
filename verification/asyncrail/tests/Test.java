// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;
import com.mojang.blaze3d.vertex.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader;
import com.portofino.realtrainmodunofficial.rail.RailDefinition;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
public class Test {
 public static void main(String[] args) throws Exception {
  RenderSystem.initRenderThread();
  var mode = VertexFormat.Mode.QUADS;
  for(var format: List.of(DefaultVertexFormat.NEW_ENTITY,DefaultVertexFormat.BLOCK)){
   int n=8192;
   float[] data=new float[n*8]; int[] meta=new int[n*3];
   Random rand=new Random(123);
   for(int i=0;i<data.length;i++)data[i]=rand.nextFloat()*2-1;
   for(int i=0;i<meta.length;i++)meta[i]=rand.nextInt();
   var input=new Packing.Input(null,mode,format,n,data,meta);
   var prepared=CompletableFuture.supplyAsync(()->Packing.pack(input)).get();
   try(var memory=new ByteBufferBuilder(n*format.getVertexSize())){
    var builder=new BufferBuilder(memory,mode,format);
    for(int i=0;i<n;i++){
     int f=i*8,m=i*3,color=meta[m];
     builder.addVertex(data[f],data[f+1],data[f+2]).setColor((color>>16)&255,(color>>8)&255,color&255,(color>>>24)&255)
      .setUv(data[f+3],data[f+4]).setOverlay(meta[m+2]).setLight(meta[m+1]).setNormal(data[f+5],data[f+6],data[f+7]);
    }
    try(var mesh=builder.buildOrThrow()){
     if(!mesh.drawState().equals(prepared.state()))throw new AssertionError();
     var bytes=mesh.vertexBuffer();
     for(int i=0;i<bytes.remaining();i++){
      if(i%format.getVertexSize()==format.getVertexSize()-1)continue; // unused normal padding
      if(bytes.get(i)!=prepared.bytes()[i])throw new AssertionError("vertex offset "+i);
     }
    }
   }
   System.out.println("Vertex data verified: "+prepared.bytes().length);
  }
  for(String file:List.of("qa-rail.mqo","qa-rail.mqoz")){
   var def=new RailDefinition("probe","probe",Path.of("alpha6").toAbsolutePath().toString(),"",file,"","",Map.of(),null,1,0);
   if(Assets.rendering(()->MqoModelLoader.loadModelForRail(def))!=null)throw new AssertionError("not deferred");
   MqoModelLoader.invalidateModels();
   if(Assets.rendering(()->MqoModelLoader.loadModelForRail(def))!=null)throw new AssertionError("stale job");
   for(int i=0;i<200;i++){
    Thread.sleep(10);
    var model=Assets.rendering(()->MqoModelLoader.loadModelForRail(def));
    if(model!=null){
     if(model.getTotalVertexCount()==0 || model!=Assets.rendering(()->MqoModelLoader.loadModelForRail(def)))throw new AssertionError();
     System.out.println(file+" "+model.getTotalVertexCount());break;
    }
    if(i==199)throw new AssertionError("failed to load");
   }
  }
 }
}
