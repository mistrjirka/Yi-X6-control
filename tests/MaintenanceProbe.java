package cz.actioncam;

import java.net.*;
public final class MaintenanceProbe {
    public static void main(String[] args) throws Exception {
        int port=Integer.parseInt(args[1]);
        CaptureRunner.Connector connector=()->{
            Socket s=new Socket();s.connect(new InetSocketAddress("127.0.0.1",port),3000);return s;
        };
        if(args[0].equals("format"))CameraMaintenance.format(connector,System.out::println);
        else {
            java.util.concurrent.atomic.AtomicBoolean stop=new java.util.concurrent.atomic.AtomicBoolean();
            CameraMaintenance.preview(connector,System.out::println,stop::get,()->stop.set(true));
        }
    }
}
