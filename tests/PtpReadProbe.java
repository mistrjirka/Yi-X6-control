package cz.actioncam;
import java.net.*;
import java.io.*;
public final class PtpReadProbe {
    public static void main(String[] args)throws Exception{
        int port=Integer.parseInt(args[0]);boolean bad=args[1].equals("bad");
        try(PtpIpClient client=PtpIpClient.connect(()->new Socket("127.0.0.1",port))){
            PtpIpClient.DeviceInfo info=client.deviceInfo();
            if(bad)throw new AssertionError("Invalid transaction accepted");
            if(!"Mock X6".equals(info.model))throw new AssertionError(info.model);
            int[] ids=client.storageIds();
            long[] space=client.storageInfo(ids[0]);
            if(space[1]!=30000000000L||client.battery()!=90)throw new AssertionError("Bad storage/battery");
            try{client.data(0x1016,0x5003);throw new AssertionError("Write accepted");}
            catch(IOException expected){}
        }catch(IOException e){if(!bad)throw e;System.out.println(e.getMessage());}
    }
}
