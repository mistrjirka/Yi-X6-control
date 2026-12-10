package cz.actioncam;
import java.io.*;
import java.net.*;
import java.util.*;
public final class YiDeleteProbe {
    public static void main(String[] args)throws Exception{
        String mode=args[0];
        int[] done={0};
        try(YiClient client=new YiClient(new Socket("127.0.0.1",Integer.parseInt(args[1])),m->{})){
            client.login();
            try{
                CaptureRunner.Stop stop=()->mode.equals("cancel")&&done[0]>0;
                CaptureRunner.Sink progress=name->{done[0]++;System.out.println("ACK "+name);};
                if(mode.equals("all")||mode.equals("ignored")||mode.equals("busy")||mode.equals("cancel")||mode.equals("reject")){
                    YiMediaDelete.all(client,stop,progress);
                }else{
                    List<CameraMedia.Entry> wanted=new ArrayList<>();
                    wanted.add(new CameraMedia.Entry("105MEDIA","YDXJ0001.jpg","date",mode.equals("stale")?99:1024,false));
                    if(mode.equals("duplicate"))wanted.add(wanted.get(0));
                    YiMediaDelete.selected(client,"105MEDIA",wanted,stop,progress);
                }
                System.out.println("DONE "+done[0]);
            }finally{client.command(258,null,null);}
        }
    }
}
