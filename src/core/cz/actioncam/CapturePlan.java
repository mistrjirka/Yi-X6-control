package cz.actioncam;

public final class CapturePlan {
    public final int count, gapMs, periodMs, groups, trimMs;
    public final boolean nativeTimer;
    public CapturePlan(int count,int gapMs,int periodMs,int groups,boolean nativeTimer) {
        this(count,gapMs,periodMs,groups,nativeTimer,0);
    }
    public CapturePlan(int count,int gapMs,int periodMs,int groups,boolean nativeTimer,int trimMs) {
        if(count<1||count>100) throw new IllegalArgumentException("Frames: 1 to 100");
        if(gapMs<100||gapMs>60000) throw new IllegalArgumentException("Gap: 100 to 60000 ms");
        if(periodMs<1000||periodMs>86400000) throw new IllegalArgumentException("Period: 1 to 86400 seconds");
        if((long)count*gapMs>=periodMs) throw new IllegalArgumentException("Group must fit inside the period");
        if(groups<0) throw new IllegalArgumentException("Invalid group limit");
        if(trimMs < -2000 || trimMs > 5000) throw new IllegalArgumentException("Timing correction: -2000 to 5000 ms");
        if(nativeTimer && ((long)count*gapMs-gapMs/2+trimMs<=0 ||
            (long)count*gapMs-gapMs/2+trimMs>=periodMs))
            throw new IllegalArgumentException("Native capture duration must fit within the period");
        this.trimMs=trimMs;
        this.count=count; this.gapMs=gapMs; this.periodMs=periodMs; this.groups=groups;
        this.nativeTimer=nativeTimer;
    }
    public long shotAt(long base,int frame) { return base+(long)frame*gapMs; }
    public long nativeStopAt(long base) { return base+(long)count*gapMs-gapMs/2+trimMs; }
}
