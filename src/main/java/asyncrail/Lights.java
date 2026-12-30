// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.
// Modified through 2026-12-30. Uses the RTMU RailPartsRenderer.sampleBrightness coordinate convention; see CHANGES.md.

package asyncrail;

import jp.ngt.ngtlib.renderer.GLRecorder;
import java.util.*;

/** Client-thread only. RTMU still controls the first check and the 30-frame deadline. */
public final class Lights {
    static final boolean distribute = !Boolean.getBoolean("asyncrail.disableBalance");
    static final boolean reuse = !Boolean.getBoolean("asyncrail.disableLightReuse");
    private static final int PERIOD = 30;
    private static final long[] load = new long[PERIOD];
    private static final Map<Long,Slot> slots = new HashMap<>();
    private static int frame;
    private record Slot(int phase,int weight,int last) {}
    private static void debit(Slot s) { load[s.phase] -= s.weight; }

    public static void clear() { slots.clear(); Arrays.fill(load,0); frame=0; }
    public static void tick() {
        ++frame;
        if ((frame & 63)==0) slots.values().removeIf(s -> {
            if (frame-s.last < 90) return false;
            debit(s);
            return true;
        });
    }
    public static int phase(long pos, int cost, int hash, int period) {
        if (!distribute || period!=PERIOD || slots.size()>=32768) return Math.floorMod(hash,period);
        var old=slots.remove(pos);
        if (old!=null) debit(old);
        int phase=Math.floorMod(hash,PERIOD);
        for (int i=0; i<PERIOD; i++) if (load[i]<load[phase]) phase=i;
        remember(pos,phase,cost);
        return Math.floorMod(Math.floorMod(frame,PERIOD)-phase,PERIOD);
    }
    private static void remember(long pos,int phase,int cost) {
        int weight=Math.clamp(cost,1,65536);
        load[phase]+=weight;
        slots.put(pos,new Slot(phase,weight,frame));
    }
    public static void checked(long pos,int cost) {
        if (!distribute) return;
        Slot old=slots.get(pos);
        if (old==null) return;
        if (old.last==frame) return;
        debit(old);
        remember(pos,Math.floorMod(frame,PERIOD),cost);
    }

    // One invocation only. Same flooring and +0.25 bias as RailPartsRenderer.sampleBrightness.
    public static boolean resample(GLRecorder commands, GLRecorder.BrightnessSampler source) {
        if (!reuse) return commands.resampleBrightness(source);
        return commands.resampleBrightness(new GLRecorder.BrightnessSampler() {
            private double x=Double.NaN,y,z;
            private int light;
            public int sample(double a,double b,double c) {
                double i=Math.floor(a),j=Math.floor(b+0.25D),k=Math.floor(c);
                if(i!=x || j!=y || k!=z){
                    light=source.sample(a,b,c);
                    x=i; y=j; z=k;
                }
                return light;
            }
        });
    }
}
