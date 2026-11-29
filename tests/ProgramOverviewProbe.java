package cz.actioncam;

import java.util.*;

public final class ProgramOverviewProbe {
    private static int n;
    private static final AutonomousProgram PROGRAM=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,60,"12M","");
    private static final Map<String,List<String>> OPTIONS=new LinkedHashMap<>();
    private static final Map<String,String> SETTINGS=new LinkedHashMap<>();
    static {
        OPTIONS.put("system_default_mode",Arrays.asList("record","capture"));
        OPTIONS.put("capture_default_mode",Arrays.asList("precise quality","precise quality cont."));
        OPTIONS.put("auto_power_off",Arrays.asList("off","3 minutes"));
        OPTIONS.put("precise_cont_time",Arrays.asList("0.5 sec","2 sec","10 sec"));
        OPTIONS.put("photo_size",Arrays.asList("8M","12M"));
        SETTINGS.putAll(PROGRAM.requiredSettings(OPTIONS));
    }
    private static void check(boolean b,String description){if(!b)throw new AssertionError(description);n++;}
    private static ProgramOverview view(AutonomousProgram p,boolean online){
        return ProgramOverview.from(p.model,ProgramRepository.get(),p,online);
    }
    private static void read(boolean present,AutonomousProgram p,boolean match,String checkpoint,long photos){
        ProgramRepository.update(CameraModel.YI,"wifi|camera",new YiProgramStore.Inspection(present,p,checkpoint,match),
            31000000000L,photos,SETTINGS,OPTIONS);
    }
    public static void main(String[] args){
        ProgramRepository.invalidate(CameraModel.YI);
        ProgramOverview o=view(PROGRAM,false);
        check(o.action==ProgramOverview.Action.READ,"offline must request camera check");
        check(!o.installedVerified&&o.activity.equals("Not verified"),"initial no proof");
        read(false,null,false,"",12);
        o=view(PROGRAM,true);
        check(o.action==ProgramOverview.Action.INSTALL&&o.resolved!=null,"install enabled only after validation");
        check(o.installed.equals("Not installed"),"not installed");
        check(view(PROGRAM,false).action==ProgramOverview.Action.READ,"last read not authority while offline");
        AutonomousProgram invalid=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,60,"5M","");
        check(view(invalid,true).action==ProgramOverview.Action.EDIT,"unsupported resolution not installable");
        read(true,PROGRAM,true,"",12);
        o=view(PROGRAM,true);
        check(o.installedVerified&&o.matching,"exact installed readback");
        check(o.action==ProgramOverview.Action.START_GUIDE,"same program no duplicate install");
        check(o.activity.equals("Not verified"),"installed is not running");
        check(view(invalid,true).action==ProgramOverview.Action.CHANGE_GUIDE,"replacement guide");
        AutonomousProgram current=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,60,"","");
        check(view(current,true).matching,"current resolution resolved to readback");
        read(true,PROGRAM,true,"100",12);
        check(ProgramRepository.get().activity==ProgramRepository.Activity.CHECKPOINT_SEEN,"first checkpoint not live proof");
        read(true,PROGRAM,true,"101",12);
        check(ProgramRepository.get().activity==ProgramRepository.Activity.CHECKPOINT_ADVANCED,"checkpoint without files");
        read(true,PROGRAM,true,"102",16);
        o=view(PROGRAM,true);
        check(o.activity.equals("+4 JPEGs since last check"),"display actual count only");
        check(o.installedVerified,"installation still verified");
        check(view(PROGRAM,false).activity.equals("Not currently verified"),"disconnect invalidates live status");
        read(true,PROGRAM,false,"103",20);
        check(view(PROGRAM,true).activity.equals("Not verified"),"settings mismatch cannot imply correct program");
        check(view(PROGRAM,true).action==ProgramOverview.Action.CHANGE_GUIDE,"mismatch recovery");
        ProgramRepository.failed(CameraModel.YI,"Read error");
        o=view(PROGRAM,true);
        check(!o.fresh&&!o.installedVerified,"failed read is stale");
        check(ProgramRepository.get().protectedCamera(),"failed read preserves safety guard");
        check(o.action==ProgramOverview.Action.READ,"failed read requires retry");
        read(true,null,false,"",-1);
        check(view(PROGRAM,true).action==ProgramOverview.Action.CHANGE_GUIDE,"foreign script not overwriteable");
        ProgramRepository.lamax("wifi|x6",32000000000L,Collections.emptyMap());
        AutonomousProgram x6=new AutonomousProgram(CameraModel.LAMAX,AutonomousProgram.Mode.CONTINUOUS,1,20000,20,"12 MP","");
        o=view(x6,true);
        check(o.action==ProgramOverview.Action.MANUAL_GUIDE,"Lamax manual setup");
        check(!o.installedVerified&&o.activity.equals("Not verified"),"no invented Lamax state");
        check(o.resolved==null,"no Lamax script upload");
        check(ProgramOverview.cadence(PROGRAM).equals("Target 4 photos / ~1 min"),"target timing shown");
        check(ProgramOverview.cadence(x6).equals("1 photo / 20 s"),"Lamax actual interval");
        System.out.println(n+"/"+n+" program overview cases passed");
    }
}
