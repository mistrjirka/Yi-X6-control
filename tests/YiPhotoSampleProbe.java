package cz.actioncam;

import java.io.*;
import java.net.*;
import java.util.*;

public final class YiPhotoSampleProbe {
    public static void main(String[] args)throws Exception{
        int port=Integer.parseInt(args[0]);String scenario=args[1];
        try(YiClient client=new YiClient(new Socket("127.0.0.1",port),m->{})){
            client.login();
            try{
                Map<String,String> before=client.settings();
                Map<String,List<String>> options=Collections.singletonMap("photo_size",Arrays.asList("8M","12M"));
                if("clock-sync".equals(scenario)||"clock-reject".equals(scenario)){
                    try{
                        String floor=YiClock.sync(client,m->{});
                        if(!"clock-sync".equals(scenario)||floor.length()!=14)throw new AssertionError("Clock unexpectedly accepted");
                    }catch(IOException expected){
                        if(!"clock-reject".equals(scenario))throw expected;
                    }
                    return;
                }
                PhotoSizeSample result=null;
                try{
                    result=YiPhotoSample.run(client,before,options,"unsupported".equals(scenario)?"99M":"12M",()->false,m->{});
                }catch(IOException expected){
                    if("sample".equals(scenario))throw expected;
                }
                if("sample".equals(scenario)){
                    if(result==null||result.bytes!=2870123||!result.resolution.equals("12M")||!result.quality.equals("super fine")||
                        !result.filename.endsWith("YDXJ0002.JPG"))throw new AssertionError("Incorrect measured JPEG");
                }else if(result!=null)throw new AssertionError("Ambiguous/unsupported test accepted");
                for(String key:Arrays.asList("system_mode","capture_mode","photo_size"))
                    if(!before.get(key).equals(client.settings().get(key)))throw new AssertionError("Restore mismatch "+key);
            }finally{client.command(258,null,null);}
        }
    }
}
