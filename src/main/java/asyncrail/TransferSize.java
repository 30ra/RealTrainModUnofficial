// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

/** Render-thread EWMA of submission cost, bounded even on very fast drivers. */
final class TransferSize {
    static final int MIN=16*1024, MAX=1024*1024;
    private double nanosPerByte=2.0;
    private int next=128*1024;
    int bytes() {
        long remaining=UploadBudget.remaining();
        int estimate=(int)Math.clamp(remaining*.65/nanosPerByte,MIN,MAX);
        return Math.min(UploadBudget.remainingBytes(),Math.min(next,estimate));
    }
    void measured(int bytes,long elapsed) {
        if(bytes<=0)return;
        double rate=Math.clamp((double)Math.max(1,elapsed)/bytes,.05,1000);
        nanosPerByte=.8*nanosPerByte+.2*rate;
        int goal=(int)Math.clamp(UploadBudget.remaining()*.65/nanosPerByte,MIN,MAX);
        next=Math.clamp(goal,Math.max(MIN,next/2),Math.min(MAX,next+next/4));
    }
}
