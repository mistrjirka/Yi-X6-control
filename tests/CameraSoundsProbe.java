package cz.actioncam;

import java.io.*;
import java.net.*;
import java.util.*;

public final class CameraSoundsProbe {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        if(args.length>0){protocol(Integer.parseInt(args[0]),args[1]);return;}
        Map<String,List<String>> options=Collections.singletonMap(CameraSounds.KEY,Arrays.asList("high","low","mute","unexpected"));
        check(CameraSounds.choices(options).equals(Arrays.asList("mute","low","high")),"Clear, ordered known choices");
        check(CameraSounds.choices(Collections.singletonMap(CameraSounds.KEY,Arrays.asList("low"))).equals(Arrays.asList("low")),"No invented mute choice");
        check(CameraSounds.choices(Collections.emptyMap()).isEmpty(),"No guessed options");
        check("Muted".equals(CameraSounds.label("mute"))&&"Quiet".equals(CameraSounds.label("low"))&&
            "Loud".equals(CameraSounds.label("high")),"Sound labels");
        ProgramRepository.State current=new ProgramRepository.State(CameraModel.YI,ProgramRepository.Installed.MANAGED,
            null,false,"","","","camera-one",-1,123,-1,Collections.singletonMap(CameraSounds.KEY,"mute"),options);
        CameraSounds.State sound=CameraSounds.get(current);
        check(CameraSounds.fresh(sound,CameraModel.YI,true,"camera-one"),"Installed program does not block sound readback");
        check(!CameraSounds.fresh(sound,CameraModel.YI,false,"camera-one"),"Disconnected value is stale");
        check(!CameraSounds.fresh(sound,CameraModel.YI,true,"camera-two"),"Other camera value is stale");
        check(!CameraSounds.fresh(sound,CameraModel.LAMAX,true,"camera-one"),"Other model value is stale");
        check(!CameraSounds.fresh(sound,CameraModel.YI,true,""),"Unknown source is stale");
        CameraSounds.failed("write failed");
        check(!CameraSounds.fresh(CameraSounds.get(current),CameraModel.YI,true,"camera-one"),"Older program read cannot hide a sound failure");
        ProgramRepository.State failed=new ProgramRepository.State(CameraModel.YI,ProgramRepository.Installed.MANAGED,
            null,false,"","","write failed","camera-one",-1,123,-1,Collections.singletonMap(CameraSounds.KEY,"mute"),options);
        check(!CameraSounds.fresh(failed,CameraModel.YI,true,"camera-one"),"Failed write never displays current verified value");
        System.out.println("PASS camera-sounds choices and source/readback state");
    }
    private static void protocol(int port,String scenario)throws Exception{
        try(YiClient client=new YiClient(new Socket("127.0.0.1",port),m->{})){
            client.login();
            try{
                Map<String,String> before=client.settings();
                boolean reading="read".equals(scenario);
                boolean success=reading||"modern".equals(scenario)||"legacy".equals(scenario)||"active".equals(scenario);
                String requested="unadvertised".equals(scenario)?"off":"mute";
                boolean accepted=false;
                try{
                    CameraSounds.run(client,before,!reading,requested,"camera-one",()->false,m->{});
                    accepted=true;
                }catch(IOException expected){
                    CameraSounds.failed(expected.getMessage());
                    if(success)throw expected;
                }
                check(accepted==success,"Unexpected setting result for "+scenario);
                CameraSounds.State sound=CameraSounds.get(ProgramRepository.get());
                check(CameraSounds.fresh(sound,CameraModel.YI,true,"camera-one")==success,"Incorrect verified sound state");
                if(reading)return;
                Map<String,String> after=client.settings();
                for(Map.Entry<String,String> e:before.entrySet())
                    if(!CameraSounds.KEY.equals(e.getKey()))check(e.getValue().equals(after.get(e.getKey())),"Capture setting changed: "+e.getKey());
                if(success)check("mute".equals(after.get(CameraSounds.KEY)),"Mute not read back");
            }finally{client.command(258,null,null);}
        }
    }
}
