// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader;
import com.portofino.realtrainmodunofficial.client.render.*;
import jp.ngt.ngtlib.renderer.GLRecorder;
import asyncrail.mixin.*;

public class Verify {
 static Object field(Object obj,String name)throws Exception{
  var f=obj.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(obj);
 }
 public static void main(String[] args)throws Exception {
  RenderSystem.initRenderThread();
  var pending=Normals.class.getDeclaredField("pending");pending.setAccessible(true);
  String pack=Path.of("alpha6").toAbsolutePath().toString();
  MqoModelLoader.MqoModel model=null;
  for(boolean smooth:List.of(false,true)){
   for(String file:List.of("qa-rail.mqo","qa-rail.mqoz")){
    MqoModelLoader.invalidateModels();
    var expected=MqoModelLoader.loadModelFromPack(pack,file,Map.of(),"",smooth);
    MqoModelLoader.invalidateModels();
    boolean ran=false;
    Map<?,?> prebuilt=Map.of();
    for(int i=0;i<200;i++){
     model=Assets.rendering(()->MqoModelLoader.loadModelFromPack(pack,file,Map.of(),"",smooth));
     Map<?,?> jobs=(Map<?,?>)pending.get(null);
     if(!jobs.isEmpty()){
      ran=true;
      Object completed=((CompletableFuture<?>)jobs.values().iterator().next()).get(5,TimeUnit.SECONDS);
      prebuilt=(Map<?,?>)field(completed,"batches");
     }
     if(model!=null)break;
     Thread.sleep(5);
    }
    if(!ran || model==null || model.getBatchCount()!=expected.getBatchCount())throw new AssertionError("normals "+ran);
    if(prebuilt.size()!=model.getBatchCount())throw new AssertionError("Expected worker-built batches");
    for(Object batch:model.batchesView()) {
     if(!prebuilt.containsValue(batch))throw new AssertionError("Worker batch not reused");
    }
    for(int i=0;i<model.getBatchCount();i++){
     for(String name:List.of("data","biasNormals")){
      float[] a=(float[])field(expected.batchesView().get(i),name),b=(float[])field(model.batchesView().get(i),name);
      if(!Arrays.equals(a,b))throw new AssertionError(name);
     }
    }
    System.out.println("Normals and worker batches matched "+file+" smoothing="+smooth);
   }
  }
  GLRecorder invalid=new GLRecorder();
  invalid.pop();
  if(new Replay().compile(invalid,model,0,0))throw new AssertionError("unbalanced");
  GLRecorder block=new GLRecorder();
  block.renderBlock(new Object(),0,0,0);
  if(new Replay().compile(block,model,0,0))throw new AssertionError("block");
  System.out.println("Unsupported commands rejected");
  GLRecorder rec=new GLRecorder();
  rec.push();rec.translate(2,-3,5);rec.rotate(30,0,1,0);rec.scale(2,1,0.5f);rec.brightness(1234);
  rec.renderGroups(((Map<String,?>)field(model,"batchesByNormalizedGroup")).keySet());rec.pop();
  Replay plan=new Replay();
  MqoModelLoader.captureMode=true;
  if(!plan.compile(rec,model,12,0))throw new AssertionError("unsupported");
  var packed=CompletableFuture.supplyAsync(plan::run).get();
  if(packed.isEmpty())throw new AssertionError("empty");
  MeshCapture.Source source=new MeshCapture.Source();
  PoseStack pose=new PoseStack();pose.pushPose();pose.translate(2f,-3f,5f);pose.mulPose((org.joml.Quaternionf)rec.getCommands().get(2).payload);pose.scale(2,1,0.5f);model.renderNamedGroups(pose,source,1234,0,false,((Map<String,?>)field(model,"batchesByNormalizedGroup")).keySet(),null);pose.popPose();
  var sinks=((SourceView)(Object)source).asyncrailSinks();
  if(sinks.size()!=packed.size())throw new AssertionError();
  for(var result:packed){
    var type=result.type();var sink=(SinkView)sinks.get(type);
    var original=Packing.pack(new Packing.Input(type,type.mode(),type.format(),sink.asyncrailCount(),sink.asyncrailData(),sink.asyncrailMeta()));
    if(result.elements()==null && !result.state().equals(original.state()))throw new AssertionError();
    byte[] expanded=Geometry.expand(result);
    if(expanded.length!=original.bytes().length)throw new AssertionError("length");
    if(Features.indexing && result.elements()==null)throw new AssertionError("index path not exercised");
    int stride=type.format().getVertexSize();
    for(int i=0;i<expanded.length;i++)
     if(i%stride!=stride-1 && expanded[i]!=original.bytes()[i])throw new AssertionError("vertex "+i);
  }
  System.out.println("Replay matched "+source.totalVertices());
 }
}
