package cz.actioncam;

import java.io.*;
import java.net.*;
import java.util.*;

public final class MediaProbe {
    public static void main(String[] args) throws Exception {
        String mode=args[0];
        if(mode.equals("url")){
            CameraMedia.Entry e=new CameraMedia.Entry("105MEDIA","YDXJ 001.jpg","date",20,false);
            System.out.println(CameraMedia.url("192.168.42.1",e));
            try {
                CameraMedia.url("192.168.42.1",new CameraMedia.Entry("105MEDIA","../x.jpg","date",1,false));
                throw new AssertionError("Unsafe path accepted");
            }catch(IOException expected){}
            try {
                CameraMedia.url("192.168.42.1",new CameraMedia.Entry("../outside","x.jpg","date",1,false));
                throw new AssertionError("Unsafe folder accepted");
            }catch(IOException expected){}
            return;
        }
        if(mode.equals("list")){
            try(YiClient client=new YiClient(new Socket("127.0.0.1",Integer.parseInt(args[1])),m->{})){
                client.login();
                for(CameraMedia.Entry e:CameraMedia.list(client,args[2]))
                    System.out.println(e.key()+"|"+e.bytes+"|"+e.mime+"|"+e.date);
                client.command(258,null,null);
            }
            return;
        }
        byte[] expected="camera photo sample".getBytes("UTF-8");
        CameraMedia.Entry entry=new CameraMedia.Entry("105MEDIA","YDXJ0001.jpg","date",expected.length,false);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        long[] progress={0};
        HttpURLConnection conn=(HttpURLConnection)new URL(args[1]).openConnection();
        long copied=CameraMedia.copy(conn,entry,out,()->mode.equals("cancel"),(done,total)->progress[0]=done);
        if(copied!=expected.length||progress[0]!=copied||!Arrays.equals(out.toByteArray(),expected))
            throw new AssertionError("Unexpected transfer result");
        System.out.println("Copied "+copied+" bytes exactly");
    }
}
