// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import java.lang.invoke.*;
import java.util.*;

public final class Faces {
    private static final boolean disabled = Boolean.getBoolean("asyncrail.disableFaces");
    private static volatile MethodHandle polygon;
    private final List<Runnable> commands = new ArrayList<>();
    private List<?> source;
    private List<?> snapshot;

    static void nextObject() {
        Faces faces = Normals.recording();
        if (faces != null) faces.source = null;
    }

    public static void emit(MethodHandles.Lookup access, List<?> vertices, int[] indices, float[] uv,
                            int count, Object builder, int mirror) {
        MethodHandle target = polygon;
        if (target == null) {
            try {
                Class<?> owner = access.lookupClass();
                Class<?> batch = Class.forName(owner.getName()+"$BatchBuilder", false, owner.getClassLoader());
                MethodType type = MethodType.methodType(void.class,List.class,int[].class,float[].class,
                                                        int.class,batch,int.class);
                polygon = target = access.findStatic(owner,"addPolygonFan",type)
                    .asType(type.changeParameterType(4,Object.class));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        }
        Faces faces = disabled ? null : Normals.recording();
        if (faces == null) {
            runPolygon(vertices,indices,uv,count,builder,mirror);
            return;
        }
        // MqoReader clears and refills this list at each verticesStart.
        if (faces.source != vertices || faces.snapshot.size() != vertices.size()) {
            faces.source = vertices;
            faces.snapshot = List.copyOf(vertices);
        }
        List<?> copy = faces.snapshot;
        faces.commands.add(() -> runPolygon(copy,indices,uv,count,builder,mirror));
    }

    private static void runPolygon(List<?> vertices,int[] indices,float[] uv,int count,Object builder,int mirror) {
        try {
            polygon.invokeExact(vertices,indices,uv,count,builder,mirror);
        } catch (Error | RuntimeException e) {
            throw e;
        } catch (Throwable error) {
            throw new IllegalStateException(error);
        }
    }

    void build() {
        for (Runnable command : commands) command.run();
        commands.clear();
    }
}
