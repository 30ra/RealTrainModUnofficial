// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import java.util.*;

// Wait for a worker slot across frames, never wait on a future from the client thread.
final class Admission {
    private final Map<Object,Integer> waiting=new LinkedHashMap<>();
    boolean postpone(Object key,int now,boolean full){
        if(!Features.backpressure)return false;
        if(!full){waiting.remove(key);return false;}
        if(waiting.size()>=256 && !waiting.containsKey(key))return false;
        int start=waiting.computeIfAbsent(key,k->now);
        if(now-start<UploadBudget.patience())return true;
        waiting.remove(key);
        return false;
    }
    void expire(int now){waiting.values().removeIf(t->now-t>=32);}
    void clear(){waiting.clear();}
}
