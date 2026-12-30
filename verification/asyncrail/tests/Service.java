// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package qa;
import java.io.*;
import java.net.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.service.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.*;
import org.spongepowered.asm.launch.*;
import org.spongepowered.asm.launch.platform.container.*;
public class Service extends MixinServiceAbstract implements IClassProvider,IClassBytecodeProvider {
 public static Service instance;
 public Service(){instance=this;}
 public boolean isValid(){return true;}
 public String getName(){return "standalone";}
 public IClassProvider getClassProvider(){return this;}
 public IClassBytecodeProvider getBytecodeProvider(){return this;}
 public ITransformerProvider getTransformerProvider(){return null;}
 public IClassTracker getClassTracker(){return null;}
 public IMixinAuditTrail getAuditTrail(){return null;}
 public Collection<String> getPlatformAgents(){return List.of();}
 public IContainerHandle getPrimaryContainer(){return new ContainerHandleVirtual("qa");}
 public InputStream getResourceAsStream(String name){return Service.class.getClassLoader().getResourceAsStream(name);}
 public URL[] getClassPath(){return new URL[0];}
 public Class<?> findClass(String n)throws ClassNotFoundException{return findClass(n,false);}
 public Class<?> findClass(String n,boolean init)throws ClassNotFoundException{return Class.forName(n,init,getClass().getClassLoader());}
 public Class<?> findAgentClass(String n,boolean init)throws ClassNotFoundException{return findClass(n,init);}
 public ClassNode getClassNode(String n)throws IOException{return getClassNode(n,false,0);}
 public ClassNode getClassNode(String n,boolean transform)throws IOException{return getClassNode(n,false,0);}
 public ClassNode getClassNode(String n,boolean transform,int flags)throws IOException{try(var in=getResourceAsStream(n.replace('.','/')+".class")){var node=new ClassNode();new ClassReader(in).accept(node,flags);return node;}}
 public MixinEnvironment.Phase getInitialPhase(){return MixinEnvironment.Phase.DEFAULT;}
 public static void main(String[] args)throws Exception{
  MixinBootstrap.init();var env=MixinEnvironment.getDefaultEnvironment();env.setSide(MixinEnvironment.Side.CLIENT);
  Mixins.addConfiguration("asyncrail.mixins.json");var tr=instance.getInternal(IMixinTransformerFactory.class).createTransformer();
  for(String tail:List.of("render.RailDrawQueue$Draw","jp.ngt.rtm.render.RailPartsRenderer","model.MqoModelLoader","model.MqoModelLoader$Batch","model.MqoModelLoader$BatchBuilder","model.MqoModelLoader$MqoModel","render.RailScriptRenderers","render.RailScriptRenderers$Part","render.MeshCapture$Source","render.MeshCapture$Sink","asyncrail.mixin.ZipLookup","com.mojang.blaze3d.vertex.VertexBuffer","com.mojang.blaze3d.platform.NativeImage","render.DynamicTextureRegistry","net.minecraft.client.renderer.texture.AbstractTexture","net.minecraft.client.renderer.texture.DynamicTexture")){
   String n=(tail.startsWith("asyncrail.") || tail.startsWith("jp.") || tail.startsWith("com.") || tail.startsWith("net.")) ? tail : "com.portofino.realtrainmodunofficial.client."+tail;var cn=instance.getClassNode(n);
   if(!tr.transformClass(env,n,cn))throw new AssertionError(n);
   var w=new ClassWriter(ClassWriter.COMPUTE_FRAMES);cn.accept(w);
   var out=java.nio.file.Path.of("alpha6/transformed",n.replace('.','/')+".class");
   java.nio.file.Files.createDirectories(out.getParent());java.nio.file.Files.write(out,w.toByteArray());
   System.out.println("Applied mixin to "+n);
  }
 }
}
