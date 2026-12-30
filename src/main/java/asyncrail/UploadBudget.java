// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

public final class UploadBudget {
    private static final long limit = Math.clamp(Integer.getInteger("asyncrail.uploadMicros",1500),0,16000)*1000L;
    private static final int byteLimit=Math.clamp(Integer.getInteger("asyncrail.uploadKiB",1024),0,8192)*1024;
    private static int byteAllowance=byteLimit,bytesUsed;
    private static long used, modelUsed, previous;
    private static long allowance = limit;
    private static int transfers,stableFrames;
    private static long interval;

    static void begin(long now) {
        long elapsed = now - previous;
        previous = now;
        interval=elapsed;
        stableFrames=elapsed>0 && elapsed<15_000_000L?Math.min(60,stableFrames+1):0;
        allowance = elapsed > 20_000_000L ? limit/2 : limit;
        byteAllowance=elapsed>20_000_000L?byteLimit/2:byteLimit;
        bytesUsed=0;
        used = 0;
        modelUsed = 0;
        transfers = 0;
    }
    static boolean available() {
        return previous==0 || transfers==0 ||
            (limit==0 || used<allowance) && (byteLimit==0 || bytesUsed<byteAllowance);
    }
    public static void charge(long nanos) {
        used += Math.max(0,nanos);
        transfers++;
    }
    static int remainingBytes() {
        return previous==0 || byteLimit==0 ? TransferSize.MAX : Math.max(0,byteAllowance-bytesUsed);
    }
    static void chargeBytes(int bytes) {
        bytesUsed+=Math.max(0,bytes);
    }

    static long remaining() {
        return previous==0 || limit==0 ? 1_500_000 : Math.max(0,allowance-used);
    }

    static long spareForPrewarm() {
        if(stableFrames<4 || used!=0 || modelUsed!=0 || transfers!=0)return 0;
        return Math.max(0,Math.min(remaining(),(16_666_667L-interval)/2));
    }

    static boolean modelAvailable() {
        return available() && (previous == 0 || limit == 0 || modelUsed < allowance);
    }

    static void chargeModel(long nanos) {
        modelUsed += Math.max(0,nanos);
    }

    static int patience() {
        return allowance < limit ? 12 : 6;
    }
}
