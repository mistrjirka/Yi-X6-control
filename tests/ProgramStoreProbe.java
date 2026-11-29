package cz.actioncam;
import java.net.*;
import java.util.*;

public final class ProgramStoreProbe {
    public static void main(String[] args)throws Exception{
        int port=Integer.parseInt(args[0]),data=Integer.parseInt(args[1]);
        String test=args[2];
        AutonomousProgram program=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,60,"12M","");
        if(test.startsWith("daily"))program=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,60,"12M","",
            DailySchedule.parse("420-1140"),"20261129100000");
        try(YiClient client=new YiClient(new Socket("127.0.0.1",port),m->{})){
            client.login();
            try{
                Map<String,String> actual=client.settings();
                Map<String,List<String>> options=YiSettings.readOptions(client,actual);
                YiProgramStore store=new YiProgramStore(client,()->new Socket("127.0.0.1",data),()->false);
                if(test.equals("install")||test.equals("daily")){
                    YiProgramStore.Inspection initial=store.inspect(actual,options);
                    if(initial.present)throw new AssertionError("Unexpected startup file");
                    YiProgramStore.Inspection result=store.install(program,actual,options);
                    if(!result.present||!result.settingsMatch||result.program==null||!result.program.id().equals(program.id()))
                        throw new AssertionError("Missing exact readback");
                }else {
                    try{
                        store.install(program,actual,options);
                        throw new AssertionError("Unexpected installation success");
                    }catch(java.io.IOException expected){System.out.println(expected.getMessage());}
                }
            }finally{client.command(258,null,null);}
        }
    }
}
