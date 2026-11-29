package cz.actioncam;

import java.io.*;
import java.net.*;
import java.util.*;

/** Exercises independently implemented wire protocol against a strict fake camera. */
public final class LamaxProtocolProbe {
    public static void main(String[] args)throws Exception{
        int port=Integer.parseInt(args[0]);String scenario=args[1];
        try(PtpIpClient client=PtpIpClient.connect(()->new Socket("127.0.0.1",port))){
            PtpIpClient.DeviceInfo info=client.deviceInfo();
            LamaxCamera camera=new LamaxCamera(client,info);
            AutonomousProgram draft=new AutonomousProgram(CameraModel.LAMAX,AutonomousProgram.Mode.CONTINUOUS,
                1,20000,20,"4000x3000","");
            LamaxCamera.State initial=camera.read();
            switch(scenario){
                case "start":
                    if(!initial.supports(draft))throw new AssertionError("Expected supported draft");
                    camera.start(draft);
                    LamaxCamera.State active=camera.read();
                    if(!active.running()||active.interval!=20||active.duration!=65535||!active.resolution.equals("4000x3000"))
                        throw new AssertionError("Incorrect camera-side settings");
                    // Browsing, thumbnails and downloads must not change capture mode.
                    media(client,info);
                    if(!camera.read().running())throw new AssertionError("Media changed capture mode");
                    camera.stop();
                    if(!camera.read().idle())throw new AssertionError("Stop not verified");
                    break;
                case "unsupported":
                    if(initial.canStart)throw new AssertionError("Unlimited duration unsupported");
                    reject(()->camera.start(draft));break;
                case "busy":
                    if(initial.canStart||!initial.running())throw new AssertionError("Active capture gate");
                    reject(()->camera.start(draft));media(client,info);break;
                case "ignored":
                    reject(()->camera.start(draft));
                    if(camera.read().running())throw new AssertionError("Unexpected active mode");break;
                case "empty":
                    reject(()->camera.start(draft));break;
                case "sample":
                    PhotoSizeSample sample=camera.measurePhoto("4000x3000",()->false,m->{});
                    if(sample.bytes!=14||!sample.resolution.equals("4000x3000")||
                        !camera.read().resolution.equals("2560x1920"))throw new AssertionError("Incorrect measurement/restore");
                    break;
                case "sample-busy":
                    reject(()->camera.measurePhoto("4000x3000",()->false,m->{}));break;
                case "sample-unsupported":
                    reject(()->camera.measurePhoto("9000x9000",()->false,m->{}));break;
                case "single":
                    camera.takePhoto(()->false);break;
                case "no-photo":
                    reject(()->camera.takePhoto(()->false));break;
                case "catalog":
                    media(client,info);break;
                default:throw new AssertionError(scenario);
            }
        }
        System.out.println("PASS "+scenario);
    }
    private interface Checked {void run()throws Exception;}
    private static void reject(Checked checked)throws Exception{
        try{checked.run();}catch(IOException expected){return;}
        throw new AssertionError("Expected failure");
    }
    private static void media(PtpIpClient client,PtpIpClient.DeviceInfo info)throws Exception{
        try(MediaAccess media=new PtpMediaAccess(client,info)){
            List<CameraMedia.Entry> folders=media.list("",()->false);
            if(folders.size()!=1)throw new AssertionError("Expected one virtual folder");
            String folder=folders.get(0).name;
            List<CameraMedia.Entry> entries=media.list(folder,()->false);
            if(entries.size()!=2||entries.get(0).handle==entries.get(1).handle||
                entries.get(0).key().equals(entries.get(1).key()))throw new AssertionError("Duplicate filename identity lost");
            CameraMedia.Entry e=entries.get(0);
            List<CameraMedia.Entry> verified=media.candidates(folder,new long[]{e.handle},()->false);
            if(!e.sameFile(verified.get(0)))throw new AssertionError("Media identity mismatch");
            byte[] thumb=media.thumbnail(e,()->false);
            if(thumb==null||thumb.length!=4)throw new AssertionError("Thumbnail");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            media.copy(e,bytes,true,()->false,(n,t)->{});
            if(bytes.size()!=e.bytes)throw new AssertionError("Transfer size");
        }
    }
}
