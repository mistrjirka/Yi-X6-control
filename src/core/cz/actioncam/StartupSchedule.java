package cz.actioncam;

import java.util.Locale;

/** The saved app-launch program and its observed execution are distinct.
 * No successful status is inferred from a toggle or an acknowledged shutter command.
 */
public final class StartupSchedule {
    public enum Phase {
        DISABLED, SAVED, WAITING, COUNTDOWN, STARTING, RUNNING, WORKING,
        COMPLETED, STOPPED, CANCELLED, FAILED, INVALID
    }
    public static final class Snapshot {
        public final Phase phase;
        public final CapturePlan plan;
        public final int groups, group;
        public final long photos, lastCompleteAt;
        public final String detail;
        Snapshot(Phase phase,CapturePlan plan,int groups,int group,long photos,long lastCompleteAt,String detail){
            this.phase=phase;this.plan=plan;this.groups=groups;this.group=group;
            this.photos=photos;this.lastCompleteAt=lastCompleteAt;this.detail=detail;
        }
        public boolean active(){return phase==Phase.STARTING||phase==Phase.RUNNING||phase==Phase.WORKING;}
    }
    private Phase phase=Phase.DISABLED;
    private CapturePlan plan;
    private int groups,group;
    private long photos,lastCompleteAt;
    private String detail="";
    public static String describe(CapturePlan p){
        if(p==null)return "No valid saved program";
        String gap=java.math.BigDecimal.valueOf(p.gapMs,3).stripTrailingZeros().toPlainString();
        return p.count+" photos · "+gap+" s apart · every "+(p.periodMs/1000)+" s"+
            (p.groups==0?"":" · "+p.groups+" groups");
    }
    public synchronized Snapshot snapshot(){return new Snapshot(phase,plan,groups,group,photos,lastCompleteAt,detail);}
    public synchronized void configure(boolean enabled,CapturePlan saved,boolean launch,String error){
        plan=saved;groups=group=0;photos=lastCompleteAt=0;detail="";
        if(!enabled)phase=Phase.DISABLED;
        else if(saved==null||error!=null){phase=Phase.INVALID;detail=error==null?"Save a valid schedule first":error;}
        else phase=launch?Phase.WAITING:Phase.SAVED;
    }
    public synchronized void waiting(){
        if(phase==Phase.COUNTDOWN||phase==Phase.WAITING)phase=Phase.WAITING;
    }
    public synchronized void countdown(){if(phase==Phase.WAITING)phase=Phase.COUNTDOWN;}
    public synchronized void cancelled(){
        if(phase==Phase.WAITING||phase==Phase.COUNTDOWN){phase=Phase.CANCELLED;detail="Automatic start cancelled for this launch";}
    }
    public synchronized void starting(CapturePlan loaded){
        plan=loaded;phase=Phase.STARTING;groups=group=0;photos=lastCompleteAt=0;detail="";
    }
    public synchronized void groupStarted(int number){
        if(!snapshot().active())return;
        group=number;phase=groups>0?Phase.WORKING:Phase.RUNNING;
    }
    public synchronized void groupFinished(int number,long saved,int expected,String evidence,boolean cancelled){
        if(!snapshot().active())return;
        group=number;
        if(cancelled)return;
        if(saved!=expected){
            phase=Phase.FAILED;detail="Group "+number+": "+saved+" of "+expected+" photos saved";
            return;
        }
        groups++;photos+=saved;lastCompleteAt=System.currentTimeMillis();
        detail=evidence;phase=Phase.WORKING;
    }
    public synchronized void failed(String reason){
        phase=Phase.FAILED;detail=reason==null?"Capture failed":reason;
    }
    public synchronized void finished(boolean cancelled){
        if(phase==Phase.FAILED)return;
        if(cancelled){phase=Phase.STOPPED;detail="Stopped by user";}
        else if(plan!=null&&plan.groups>0&&groups==plan.groups){phase=Phase.COMPLETED;}
        else {phase=Phase.FAILED;detail="Program ended before completing the requested schedule";}
    }
}
