// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;
import static org.lwjgl.opengl.GL32C.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import java.nio.*;
import org.joml.*;
import org.lwjgl.opengl.GL;
import java.util.*;
import net.minecraft.client.renderer.*;
import asyncrail.mixin.DrawView;

public class Vanilla {
    static String src(String path)throws Exception{
        try(var in=Vanilla.class.getResourceAsStream("/assets/minecraft/shaders/"+path)){
            if(in==null)throw new AssertionError("No "+path);
            return new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    static String shader(String ext)throws Exception{
        String s=src("core/rendertype_entity_cutout."+ext);
        for(String inc:List.of("light.glsl","fog.glsl"))
            s=s.replace("#moj_import <"+inc+">",src("include/"+inc).replace("#version 150",""));
        return s;
    }
    static int setup()throws Exception{
        int p=glCreateProgram();
        glAttachShader(p,Graphics.module(GL_VERTEX_SHADER,shader("vsh")));
        glAttachShader(p,Graphics.module(GL_FRAGMENT_SHADER,shader("fsh")));
        int j=0;
        for(String a:List.of("Position","Color","UV0","UV1","UV2","Normal"))glBindAttribLocation(p,j++,a);
        glBindFragDataLocation(p,0,"fragColor");glLinkProgram(p);
        if(glGetProgrami(p,GL_LINK_STATUS)==0)throw new AssertionError(glGetProgramInfoLog(p));
        glUseProgram(p);
        glUniformMatrix4fv(glGetUniformLocation(p,"ProjMat"),false,new Matrix4f().get(new float[16]));
        glUniform4f(glGetUniformLocation(p,"ColorModulator"),.8f,.5f,1,1);
        glUniform1f(glGetUniformLocation(p,"FogStart"),100);
        glUniform1f(glGetUniformLocation(p,"FogEnd"),200);
        int tex=glGenTextures();
        glBindTexture(GL_TEXTURE_2D,tex);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,1,1,0,GL_RGBA,GL_UNSIGNED_BYTE,new int[]{-1});
        return p;
    }
    record Draw(VertexBuffer asyncrailVbo,Matrix4f asyncrailPose) implements DrawView{
        public Matrix3f asyncrailNormal(){return null;}
    }
    static Packing.Packed mesh(RenderType type,float size){
        var p=Graphics.mesh(size,true);
        return new Packing.Packed(type,p.state(),p.bytes(),p.elements(),true);
    }
    static void trials(int p,boolean same)throws Exception{
        RenderType type=new RenderType(){public VertexFormat.Mode mode(){return VertexFormat.Mode.TRIANGLES;}};
        var a=mesh(type,.17f);
        var b=mesh(type,same?.17f:.22f);
        int loc=glGetUniformLocation(p,"ModelViewMat");
        GameRenderer.shader.program=p;
        boolean used=false;
        try(var v1=Packing.buffer(a);var v2=Packing.buffer(b);var v3=Packing.buffer(a)){
            var list=List.of(new Draw(v1,new Matrix4f().translation(-.55f,.1f,0)),
                             new Draw(v2,new Matrix4f().translation(.05f,-.2f,0)),
                             new Draw(v3,new Matrix4f().translation(.55f,.3f,0)));
            Regions.track(v1,a);Regions.track(v2,b);Regions.track(v3,a);
            for(int k=0;k<20;k++){
                var visible=k>=14?List.of(list.get(0),list.get(2)):list;
                Graphics.clean();
                for(var draw:visible){
                    glUniformMatrix4fv(loc,false,draw.asyncrailPose.get(new float[16]));
                    draw.asyncrailVbo.bind();draw.asyncrailVbo.draw();
                }
                var ref=Graphics.pixels();
                Graphics.clean();
                Packing.tick();Regions.plan(type,GameRenderer.shader,visible);
                int saved=0;
                for(var draw:visible){
                    glUniformMatrix4fv(loc,false,draw.asyncrailPose.get(new float[16]));
                    draw.asyncrailVbo.bind();
                    if(!Regions.draw(draw.asyncrailVbo))draw.asyncrailVbo.draw();
                    else saved++;
                }
                Regions.end();
                if(saved==3)used=true;
                if(!Arrays.equals(ref,Graphics.pixels()))throw new AssertionError("mismatch on frame "+k);
                Thread.sleep(4);
            }
        }finally{Regions.clear();}
        if(!used)throw new AssertionError("GPU optimization never used");
        System.out.println("Vanilla cutout: "+(same?"instancing":"partition")+" active, 20 frames incl. partial visibility, all pixels matched");
    }
    public static void main(String[] args)throws Exception{
        System.load(java.nio.file.Path.of("alpha6/sim/egl.so").toAbsolutePath().toString());
        if(Graphics.open()!=0)throw new AssertionError();
        try{
            GL.createCapabilities();RenderSystem.initRenderThread();glViewport(0,0,128,128);
            int p=setup();trials(p,false);trials(p,true);
        }finally{Graphics.close();}
    }
}
