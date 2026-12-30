// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;
import java.util.*;

/** Partition the visible stream in submission order. Only legal consecutive runs may merge. */
final class Partition {
    record Span(int first,int end,boolean instance){}
    static List<Span> solve(int[] vertices,Object[] shapes,int[] age,boolean batching,boolean instances){
        int n=vertices.length;
        double[] best=new double[n+1];
        int[] start=new int[n+1]; boolean[] mode=new boolean[n+1];
        for(int j=1;j<=n;j++){
            start[j]=j-1;best[j]=best[j-1]+1;
            boolean identical=true;
            int size=0,stable=90;
            for(int i=j-1;i>=Math.max(0,j-GroupProgram.LIMIT);i--){
                if(shapes[i]==null || vertices[i]<=0)break;
                identical&=shapes[i]==shapes[j-1];
                size+=vertices[i];
                if(i==j-1)continue;
                stable=Math.min(stable,age[i+1]);
                if(stable<3)break;
                boolean inst=instances && identical;
                if(!inst && (!batching || size>65535))continue;
                // Draw-call units. Amortize copy cost over observed adjacency lifetime.
                double cost=best[i]+1.15+(inst?0.02:size/(4096.0*stable))+0.008*(j-i);
                if(cost<best[j]){best[j]=cost;start[j]=i;mode[j]=inst;}
            }
        }
        List<Span> spans=new ArrayList<>();
        for(int end=n;end>0;end=start[end])spans.add(new Span(start[end],end,mode[end]));
        Collections.reverse(spans);
        return spans;
    }
}
