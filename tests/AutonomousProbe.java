package cz.actioncam;
import java.util.*;

public final class AutonomousProbe {
    static int checks=0;
    static void ok(boolean value){if(!value)throw new AssertionError("case "+checks);checks++;}
    static void rejected(Runnable run){
        try{run.run();}catch(IllegalArgumentException expected){checks++;return;}
        throw new AssertionError("Expected validation failure "+checks);
    }
    public static void main(String[] args)throws Exception{
        AutonomousProgram p=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,60,"12M (4000x3000)","");
        String script=new String(p.script(),java.nio.charset.StandardCharsets.UTF_8);
        ok(script.contains("sleep 2\nt app key shutter"));
        ok(script.contains("sleep 58\ndone"));
        ok(script.contains("while true\ndo"));
        ok(AutonomousProgram.parse(p.script()).id().equals(p.id()));
        byte[] altered=Arrays.copyOf(p.script(),p.script().length+1);
        ok(AutonomousProgram.parse(altered)==null);
        ok(AutonomousProgram.parse("unknown script".getBytes())==null);
        ok(Math.abs(p.days(32000000000L,2.8)-1.9841269841)<0.001);
        ok(Double.isNaN(p.days(-1,2.8)));
        ok(Double.isNaN(p.days(32000000000L,0)));
        AutonomousProgram burst=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.BURST,7,0,60,"12M","7p/2s");
        ok(burst.summary().contains("7-photo"));
        ok(AutonomousProgram.parse(burst.script()).id().equals(burst.id()));
        AutonomousProgram continuous=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.CONTINUOUS,1,10000,10,"","");
        ok(!new String(continuous.script()).contains("while true"));
        AutonomousProgram x6=new AutonomousProgram(CameraModel.LAMAX,AutonomousProgram.Mode.CONTINUOUS,1,20000,20,"12 MP","");
        ok(x6.summary().contains("every 20 s"));
        rejected(x6::script);
        rejected(()->new AutonomousProgram(CameraModel.LAMAX,AutonomousProgram.Mode.WINDOW,4,500,60,"",""));
        rejected(()->new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,3,500,60,"",""));
        rejected(()->new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,10,"",""));
        rejected(()->new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,60,";invalid",""));
        Map<String,List<String>> options=new HashMap<>();
        options.put("system_default_mode",Arrays.asList("record","capture"));
        options.put("capture_default_mode",Arrays.asList("precise quality","precise quality cont.","burst quality"));
        options.put("auto_power_off",Arrays.asList("off","3 minutes"));
        options.put("precise_cont_time",Arrays.asList("0.5 sec","2 sec","10 sec"));
        options.put("photo_size",Arrays.asList("12M (4000x3000)","12M"));
        options.put("burst_capture_number",Arrays.asList("7p/2s"));
        ok(p.requiredSettings(options).get("precise_cont_time").equals("0.5 sec"));
        ok(burst.requiredSettings(options).get("burst_capture_number").equals("7p/2s"));
        options.remove("photo_size");
        rejected(()->p.requiredSettings(options));
        System.out.println(checks+"/"+checks+" autonomous program cases passed");
    }
}
