package cz.actioncam;

import java.net.*;
public final class Cli {
    public static void main(String[] args) throws Exception {
        String host=args.length>0?args[0]:"192.168.42.1";
        String action=args.length>1?args[1]:"probe";
        int port=args.length>2?Integer.parseInt(args[2]):7878;
        boolean nativeTimer=action.equals("native")||action.equals("native-test");
        if(!action.equals("probe")&&!action.equals("direct")&&!action.equals("direct-test")&&!nativeTimer)
            throw new IllegalArgumentException("Use probe | direct-test | native-test | direct | native");
        CapturePlan plan=action.equals("probe")?null:new CapturePlan(
            args.length>3?Integer.parseInt(args[3]):4,
            args.length>4?Integer.parseInt(args[4]):500,
            args.length>5?Integer.parseInt(args[5]):60000,
            action.endsWith("-test")?1:0,nativeTimer);
        final Thread main=Thread.currentThread();
        final java.util.concurrent.atomic.AtomicBoolean stop=new java.util.concurrent.atomic.AtomicBoolean();
        Runtime.getRuntime().addShutdownHook(new Thread(()->{
            stop.set(true);
            try { main.join(10000); } catch(InterruptedException ignored) {}
        }));
        new CaptureRunner(()->{
            Socket s=new Socket();
            try {s.connect(new InetSocketAddress(host,port),3000); return s;}
            catch(Exception e){s.close();throw e;}
        },System.out::println,stop::get).run(plan);
        // Shutdown hook must not wait for a normally finished main thread.
    }
}
