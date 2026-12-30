// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import java.nio.*;
import java.util.*;
import org.lwjgl.system.MemoryStack;
import org.joml.Matrix4f;
import static org.lwjgl.opengl.GL32C.*;

/**
 * Optional companion to the active cutout program. Only matrix selection changes.
 * Neither the original GL program nor Minecraft's shader resources are modified.
 */
final class GroupProgram implements AutoCloseable {
    static final int LIMIT=16;
    private final int id,source,matrices,ends;
    private final boolean instanced;
    private final List<Uniform> copy=new ArrayList<>();
    private record Uniform(int src,int dst,int type,float[] scratch){
        void transfer(int original){
            if(type==GL_INT || type==GL_SAMPLER_2D || type==GL_BOOL){
                glUniform1i(dst,glGetUniformi(original,src));return;
            }
            glGetUniformfv(original,src,scratch);
            switch(type){
                case GL_FLOAT -> glUniform1f(dst,scratch[0]);
                case GL_FLOAT_VEC2 -> glUniform2fv(dst,scratch);
                case GL_FLOAT_VEC3 -> glUniform3fv(dst,scratch);
                case GL_FLOAT_VEC4 -> glUniform4fv(dst,scratch);
                case GL_FLOAT_MAT3 -> glUniformMatrix3fv(dst,false,scratch);
                case GL_FLOAT_MAT4 -> glUniformMatrix4fv(dst,false,scratch);
                default -> throw new IllegalStateException();
            }
        }
    }
    static String variant(String vs,boolean instances){
        String main="void main()";
        int p=vs.indexOf(main);
        if(p<0 || vs.contains("gl_VertexID") || vs.contains("gl_InstanceID") ||
           !vs.contains("uniform mat4 ModelViewMat;") ||
           !vs.contains("ProjMat * ModelViewMat * vec4(Position, 1.0)") ||
           vs.contains("asyncrail_"))throw new IllegalArgumentException("Unknown vertex program");
        String select=instances?"gl_InstanceID":"asyncrail_range()";
        String helper=instances?"":"uniform int asyncrail_end[16];\nint asyncrail_range(){"+
          "int n=0;for(int i=0;i<15;i++){if(gl_VertexID<asyncrail_end[i])break;n++;}return n;}\n";
        return vs.substring(0,p)+"\nuniform mat4 asyncrail_mv[16];\n"+helper+
            vs.substring(p).replace("ModelViewMat","asyncrail_mv["+select+"]");
    }

    GroupProgram(int program, boolean instances){
        source=program;instanced=instances;
        if(glGetProgrami(program,GL_ATTACHED_SHADERS)!=2 || glGetProgrami(program,GL_ACTIVE_UNIFORM_BLOCKS)!=0)
            throw new IllegalArgumentException("Unsupported shader stages");
        int[] shaders=new int[2];
        glGetAttachedShaders(program,(int[])null,shaders);
        int vert=0,frag=0;
        for(int shader:shaders){
            int kind=glGetShaderi(shader,GL_SHADER_TYPE);
            if(kind==GL_VERTEX_SHADER)vert=shader;
            if(kind==GL_FRAGMENT_SHADER)frag=shader;
        }
        if(vert==0 || frag==0 || glGetFragDataLocation(program,"fragColor")!=0)
            throw new IllegalArgumentException("Missing cutout stages");
        String fragment=glGetShaderSource(frag);
        if(fragment.contains("gl_PrimitiveID") || fragment.contains("gl_Layer") || fragment.contains("gl_ViewportIndex"))
            throw new IllegalArgumentException("Primitive-dependent fragment shader");
        String text=variant(glGetShaderSource(vert),instances);
        id=glCreateProgram();
        int module=glCreateShader(GL_VERTEX_SHADER);
        boolean ok=false;
        try(var stack=MemoryStack.stackPush()){
            glShaderSource(module,text);
            glCompileShader(module);
            if(glGetShaderi(module,GL_COMPILE_STATUS)==0)throw new IllegalStateException(glGetShaderInfoLog(module));
            glAttachShader(id,module);
            glAttachShader(id,frag);
            IntBuffer size=stack.mallocInt(1), type=stack.mallocInt(1);
            for(int i=0;i<glGetProgrami(program,GL_ACTIVE_ATTRIBUTES);i++){
                String name=glGetActiveAttrib(program,i,size,type);
                int loc=glGetAttribLocation(program,name);
                if(loc<0)throw new IllegalArgumentException("Unknown attribute");
                glBindAttribLocation(id,loc,name);
            }
            glBindFragDataLocation(id,0,"fragColor");
            glLinkProgram(id);
            if(glGetProgrami(id,GL_LINK_STATUS)==0)throw new IllegalStateException(glGetProgramInfoLog(id));
            matrices=glGetUniformLocation(id,"asyncrail_mv[0]");
            ends=glGetUniformLocation(id,"asyncrail_end[0]");
            if(matrices<0 || (!instances && ends<0))throw new IllegalArgumentException("Unexpected uniforms");
            for(int i=0;i<glGetProgrami(program,GL_ACTIVE_UNIFORMS);i++){
                String name=glGetActiveUniform(program,i,size,type);
                if(name.equals("ModelViewMat"))continue;
                int from=glGetUniformLocation(program,name),to=glGetUniformLocation(id,name);
                if(from<0 || to<0 || size.get(0)!=1)throw new IllegalArgumentException("Unexpected uniform "+name);
                int n=switch(type.get(0)){
                    case GL_INT,GL_BOOL,GL_SAMPLER_2D,GL_FLOAT -> 1;
                    case GL_FLOAT_VEC2 -> 2;
                    case GL_FLOAT_VEC3 -> 3;
                    case GL_FLOAT_VEC4 -> 4;
                    case GL_FLOAT_MAT3 -> 9;
                    case GL_FLOAT_MAT4 -> 16;
                    default -> throw new IllegalArgumentException("Unsupported uniform type");
                };
                copy.add(new Uniform(from,to,type.get(0),new float[n]));
            }
            ok=true;
        }finally{
            glDeleteShader(module);
            if(!ok)glDeleteProgram(id);
        }
    }

    boolean render(Matrix4f[] transforms,int[] limits,Runnable submit){
        if(transforms.length<2 || transforms.length>LIMIT || glGetInteger(GL_CURRENT_PROGRAM)!=source)return false;
        float[] all=new float[16*transforms.length];
        for(int i=0;i<transforms.length;i++)transforms[i].get(all,i*16);
        try{
            glUseProgram(id);
            for(var u:copy)u.transfer(source);
            glUniformMatrix4fv(matrices,false,all);
            if(!instanced)glUniform1iv(ends,limits);
            submit.run();
            return true;
        }finally{glUseProgram(source);}
    }
    @Override public void close(){glDeleteProgram(id);}
}
