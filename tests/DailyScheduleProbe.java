package cz.actioncam;

import java.nio.file.*;
import java.util.*;

public final class DailyScheduleProbe {
    private static int n;
    private static void ok(boolean b,String description){if(!b)throw new AssertionError(description);n++;}
    private static void reject(Runnable r){
        try{r.run();}catch(IllegalArgumentException expected){n++;return;}
        throw new AssertionError("Invalid schedule accepted");
    }
    static AutonomousProgram program(DailySchedule schedule){
        return new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,60,"12M","",schedule,"20261129100000");
    }
    public static void main(String[] args)throws Exception{
        DailySchedule day=DailySchedule.parse("420-1140");
        DailySchedule night=DailySchedule.parse("1320-360");
        ok(day.activeMinutes==720,"12 hours");
        ok(day.active(420)&&day.active(1139)&&!day.active(1140)&&!day.active(0),"day boundaries");
        ok(night.activeMinutes==480,"8 hours overnight");
        ok(night.active(0)&&night.active(1439)&&!night.active(360)&&night.active(1320),"midnight");
        ok(DailySchedule.ALL_DAY.activeMinutes==1440&&DailySchedule.ALL_DAY.active(0),"continuous");
        ok(DailySchedule.parse("420-540,600-720").activeMinutes==240,"multiple windows");
        reject(()->DailySchedule.parse("420-540,500-600"));
        reject(()->DailySchedule.parse("1320-360,0-30"));
        reject(()->DailySchedule.parse("420-420"));
        reject(()->DailySchedule.parse("1440-0"));
        reject(()->DailySchedule.parse("not times"));
        AutonomousProgram p=program(day);
        ok(Math.abs(p.photosPerDay()-2880)<0.001,"normal schedule storage");
        ok(Math.abs(p.days(32000000000L,2.8)-3.968253968)<0.001,"normal days");
        ok(!p.id().equals(program(night).id()),"time windows contribute to identity");
        ok(p.id().equals(p.withClockFloor("20261129100100").id()),"clock sync does not change user's draft identity");
        ok(!p.runtimeId().equals(p.withClockFloor("20261129100100").runtimeId()),"installation-specific marker");
        ok(AutonomousProgram.parse(p.script())!=null,"boot script round trip");
        ok(AutonomousProgram.parse(p.script()).clockFloor.equals(p.clockFloor),"anchor stored");
        ok(AutonomousProgram.parse(p.script()).schedule.encode().equals(day.encode()),"schedule stored");
        byte[] altered=Arrays.copyOf(p.script(),p.script().length+1);
        ok(AutonomousProgram.parse(altered)==null,"tampered boot rejected");
        List<String> files=new ArrayList<>(p.bundle().keySet());
        ok(files.size()==3&&files.get(files.size()-1).equals(AutonomousProgram.FILE),"boot uploaded last");
        reject(()->new AutonomousProgram(CameraModel.LAMAX,AutonomousProgram.Mode.CONTINUOUS,1,20000,20,"","",day,""));
        reject(()->new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.CONTINUOUS,1,2000,2,"","",day,""));
        AutonomousProgram single=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.CONTINUOUS,1,120000,120,"12M","",day,"20261129100000");
        ok(AutonomousProgram.parse(single.script()).periodSeconds==120,"custom daily single interval");
        System.out.println(n+"/"+n+" daily schedule model cases passed");
        if(args.length>0){
            Path output=Paths.get(args[0]);Files.createDirectories(output);
            AutonomousProgram fixture=args.length>1&&"night".equals(args[1])?program(night):p;
            for(Map.Entry<String,byte[]> file:fixture.bundle().entrySet())Files.write(output.resolve(file.getKey()),file.getValue());
            Files.write(output.resolve("names.txt"),Arrays.asList(YiDailyScript.helper(fixture),YiDailyScript.baseline(fixture),
                YiDailyScript.next(fixture),YiDailyScript.clock(fixture),YiDailyScript.status(fixture)));
        }
    }
}
