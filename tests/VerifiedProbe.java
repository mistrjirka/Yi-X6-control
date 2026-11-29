package cz.actioncam;

import java.net.*;
import java.util.*;

public final class VerifiedProbe {
    public static void main(String[] args)throws Exception{
        if(args[0].equals("identity")){
            Map<String,String> m=new HashMap<>();
            m.put("capture_mode","precise quality");m.put("system_mode","capture");m.put("app_status","idle");
            if(!VerifiedSession.compatible(m,false)||VerifiedSession.compatible(m,true))throw new AssertionError("Default/fallback identity");
            m.put("hw_version","YDXJ_v26L");
            if(!VerifiedSession.compatible(m,true))throw new AssertionError("Yi identity");
            m.clear();
            if(VerifiedSession.compatible(m,false))throw new AssertionError("Rejected invalid settings");
            System.out.println("PASS connection identity compatibility");return;
        }
        String action=args[0];
        try(VerifiedSession session=VerifiedSession.verify(new Socket("127.0.0.1",Integer.parseInt(args[1])),false)){
            if(action.equals("probe"))new CaptureRunner(session,System.out::println,()->false).run(null);
            else if(action.equals("preview")){
                boolean[] stop={false};
                CameraMaintenance.preview(session,System.out::println,()->stop[0],()->stop[0]=true);
            }else if(action.equals("format"))CameraMaintenance.format(session,System.out::println);
            else if(action.equals("capture")){
                CapturePlan plan=new CapturePlan(1,500,60000,1,false);
                new CaptureRunner(session,System.out::println,()->false).run(plan);
            }else if(action.equals("unclaimed")){}
            else throw new IllegalArgumentException(action);
        }
    }
}
