package cz.actioncam;
public final class StartupProbe {
    static int checks=0;
    static void expect(StartupSchedule state,StartupSchedule.Phase phase,int groups,long photos){
        StartupSchedule.Snapshot s=state.snapshot();
        if(s.phase!=phase||s.groups!=groups||s.photos!=photos)
            throw new AssertionError(s.phase+" "+s.groups+" "+s.photos+" != "+phase+" "+groups+" "+photos);
        checks++;
    }
    public static void main(String[] args){
        StartupSchedule t=new StartupSchedule();
        CapturePlan p=new CapturePlan(4,500,60000,2,true);
        t.configure(false,p,true,null);expect(t,StartupSchedule.Phase.DISABLED,0,0);
        t.configure(true,p,false,null);expect(t,StartupSchedule.Phase.SAVED,0,0);
        t.configure(true,p,true,null);expect(t,StartupSchedule.Phase.WAITING,0,0);
        t.countdown();expect(t,StartupSchedule.Phase.COUNTDOWN,0,0);
        t.waiting();expect(t,StartupSchedule.Phase.WAITING,0,0);
        t.cancelled();expect(t,StartupSchedule.Phase.CANCELLED,0,0);
        t.configure(true,null,true,"Invalid");expect(t,StartupSchedule.Phase.INVALID,0,0);
        t.starting(p);expect(t,StartupSchedule.Phase.STARTING,0,0);
        t.groupStarted(1);expect(t,StartupSchedule.Phase.RUNNING,0,0);
        t.groupFinished(1,4,4,"JPEGs verified on SD",false);expect(t,StartupSchedule.Phase.WORKING,1,4);
        t.groupStarted(2);expect(t,StartupSchedule.Phase.WORKING,1,4);
        t.groupFinished(2,4,4,"saved notifications",false);t.finished(false);expect(t,StartupSchedule.Phase.COMPLETED,2,8);
        t.starting(p);t.groupStarted(1);t.groupFinished(1,1,4,"saved notifications",false);
        t.finished(false);expect(t,StartupSchedule.Phase.FAILED,0,0);
        t.starting(p);t.groupStarted(1);t.groupFinished(1,1,4,"saved notifications",true);
        t.finished(true);expect(t,StartupSchedule.Phase.STOPPED,0,0);
        t.starting(p);t.failed("Connection failed");t.finished(false);expect(t,StartupSchedule.Phase.FAILED,0,0);
        t.starting(p);t.finished(false);expect(t,StartupSchedule.Phase.FAILED,0,0);
        System.out.println(checks+"/"+checks+" startup state cases passed");
    }
}
