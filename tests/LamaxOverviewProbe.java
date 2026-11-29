package cz.actioncam;
import java.util.*;

public final class LamaxOverviewProbe{
    private static int n;
    private static void check(boolean b,String description){if(!b)throw new AssertionError(description);n++;}
    private static final AutonomousProgram DRAFT=new AutonomousProgram(CameraModel.LAMAX,AutonomousProgram.Mode.CONTINUOUS,1,20000,20,"4000x3000","");
    private static LamaxCamera.State state(long mode,boolean start,boolean stop){
        return new LamaxCamera.State(mode,20L,65535L,"4000x3000",
            Arrays.asList("2560x1920","4000x3000"),Arrays.asList(5,20,60),start,stop,start);
    }
    private static void report(LamaxCamera.State state,long photos){
        ProgramRepository.lamax("wifi|x6",32000000000L,Collections.emptyMap(),state,photos);
    }
    private static ProgramOverview view(boolean connected){
        return ProgramOverview.from(CameraModel.LAMAX,ProgramRepository.get(),DRAFT,connected);
    }
    public static void main(String[] args){
        ProgramRepository.invalidate(CameraModel.LAMAX);
        check(view(false).action==ProgramOverview.Action.MANUAL_GUIDE,"unknown camera manual guide");
        report(state(3,true,false),-1);
        check(view(true).action==ProgramOverview.Action.LAMAX_START,"advertised native start");
        check(view(true).matching,"actual settings match");
        check(view(false).action==ProgramOverview.Action.READ,"offline no start");
        report(state(7,false,true),10);
        check(view(true).action==ProgramOverview.Action.LAMAX_STOP,"stop active mode");
        check(view(true).activity.contains("not yet verified"),"mode alone not evidence");
        report(state(7,false,true),13);
        check(view(true).activity.equals("+3 JPEGs since last check"),"measured file evidence");
        ProgramRepository.failed(CameraModel.LAMAX,"read failed");
        check(view(true).action==ProgramOverview.Action.READ,"failed check disables commands");
        report(state(7,false,false),13);
        check(view(true).action==ProgramOverview.Action.MANUAL_GUIDE,"unadvertised stop manual only");
        report(state(3,false,false),-1);
        check(view(true).action==ProgramOverview.Action.MANUAL_GUIDE,"unadvertised start manual only");
        check(ProgramOverview.from(CameraModel.LAMAX,ProgramRepository.get(),DRAFT,true).boot.contains("Manual"),"no automatic startup claims");
        System.out.println(n+"/"+n+" Lamax UI state cases passed");
    }
}
