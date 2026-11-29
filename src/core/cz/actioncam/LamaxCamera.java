package cz.actioncam;

import java.io.*;
import java.util.*;

/** Independent iCatch/PIMA interoperability implementation.
 * Camera-side native time-lapse only. Never retries a shutter or start write
 * after an uncertain result, and never starts/stops capture while browsing. */
final class LamaxCamera {
    static final int MODE=0xD604,INTERVAL=0x501B,DURATION=0x501A,IMAGE_SIZE=0x5003;
    static final long PHOTO=3,PHOTO_TIMELAPSE=7,PHOTO_TIMELAPSE_OFF=9,UNLIMITED=65535;
    static final int[] INTERVALS={2,3,5,10,20,30,60};
    final PtpIpClient client;
    final PtpIpClient.DeviceInfo info;
    LamaxCamera(PtpIpClient client,PtpIpClient.DeviceInfo info){this.client=client;this.info=info;}

    static final class State {
        final Long mode,interval,duration;
        final String resolution;
        final List<String> sizes;
        final List<Integer> intervals;
        final boolean canStart,canStop,canShoot;
        State(Long mode,Long interval,Long duration,String resolution,List<String> sizes,List<Integer> intervals,
              boolean canStart,boolean canStop,boolean canShoot){
            this.mode=mode;this.interval=interval;this.duration=duration;this.resolution=resolution;
            this.sizes=Collections.unmodifiableList(new ArrayList<>(sizes));
            this.intervals=Collections.unmodifiableList(new ArrayList<>(intervals));
            this.canStart=canStart;this.canStop=canStop;this.canShoot=canShoot;
        }
        boolean running(){return mode!=null&&mode==PHOTO_TIMELAPSE;}
        boolean idle(){return isIdle(mode);}
        boolean supports(AutonomousProgram p){
            return canStart&&intervals.contains(p.periodSeconds)&&
                (p.resolution.isEmpty()||resolution.equals(p.resolution)||sizes.contains(p.resolution));
        }
    }
    private static boolean isIdle(Long mode){return mode!=null&&(mode==1||mode==3||mode==4||mode==9||mode==10);}
    private PtpProperty describe(int code)throws IOException{
        if(!info.supports(PtpIpClient.GET_PROP_DESC)||!info.supports(PtpIpClient.GET_PROP)||!info.properties.contains(code))return null;
        try{PtpProperty p=client.descriptor(code);return p.withCurrent(client.property(p));}
        catch(PtpIpClient.Rejected ignored){return null;}
        catch(IOException e){
            // A malformed descriptor is not permission to guess its encoding.
            if(e.getMessage()!=null&&e.getMessage().startsWith("Invalid PTP property"))return null;
            throw e;
        }
    }
    private static Long number(PtpProperty p){return p!=null&&p.current instanceof Long?(Long)p.current:null;}
    private static boolean numeric(PtpProperty p){return number(p)!=null;}
    private static String text(PtpProperty p){return p!=null&&p.current instanceof String?(String)p.current:"";}
    private static boolean allows(PtpProperty p,long v){return numeric(p)&&p.canSet(v);}
    private static long idlePhotoMode(PtpProperty p){
        if(allows(p,PHOTO_TIMELAPSE_OFF))return PHOTO_TIMELAPSE_OFF;
        if(allows(p,PHOTO))return PHOTO;
        return -1;
    }
    private static boolean supportedInterval(long value){
        for(int i:INTERVALS)if(i==value)return true;return false;
    }
    State read()throws IOException{
        PtpProperty mode=describe(MODE),interval=describe(INTERVAL),duration=describe(DURATION),size=describe(IMAGE_SIZE);
        Long m=number(mode),i=number(interval),d=number(duration);
        List<Integer> periods=new ArrayList<>();
        if(numeric(interval))for(int seconds:INTERVALS)if(interval.canSet((long)seconds))periods.add(seconds);
        boolean write=info.supports(PtpIpClient.SET_PROP);
        boolean canStart=write&&isIdle(m)&&allows(mode,PHOTO_TIMELAPSE)&&idlePhotoMode(mode)>=0&&
            allows(duration,UNLIMITED)&&!periods.isEmpty();
        boolean canStop=write&&m!=null&&m==PHOTO_TIMELAPSE&&idlePhotoMode(mode)>=0;
        boolean canShoot=info.supports(PtpIpClient.GET_HANDLES)&&info.supports(PtpIpClient.INITIATE_CAPTURE)&&isIdle(m)&&
            (m==PHOTO||write&&allows(mode,PHOTO));
        return new State(m,i,d,text(size),size==null?Collections.emptyList():size.stringChoices(),periods,
            canStart,canStop,canShoot);
    }
    void requireStorage()throws IOException{
        if(!info.supports(PtpIpClient.GET_STORAGE_IDS)||!info.supports(PtpIpClient.GET_STORAGE_INFO))
            throw new IOException("Cannot verify camera SD-card capacity. Check the card on the camera.");
        int[] storage=client.storageIds();
        for(int id:storage){
            long[] space=client.storageInfo(id);
            if(space[0]>0&&space[1]>0&&space[1]<=space[0])return;
        }
        throw new IOException("No writable capacity reported. Check the SD card.");
    }
    void start(AutonomousProgram draft)throws IOException{
        if(draft.model!=CameraModel.LAMAX||draft.mode!=AutonomousProgram.Mode.CONTINUOUS||
            !supportedInterval(draft.periodSeconds))throw new IOException("Choose a supported continuous photo interval");
        State before=read();
        if(before.running())throw new IOException("Time-lapse already active. Stop it explicitly before changing settings.");
        if(!before.supports(draft))throw new IOException("Camera did not advertise unlimited photo time-lapse and these settings. Use its shutter or camera menu.");
        requireStorage();
        // Re-read descriptors after changing the preview mode. Some cameras
        // advertise different choices in photo and video mode.
        PtpProperty mode=describe(MODE);
        long target=idlePhotoMode(mode);
        client.setProperty(mode,target);
        PtpProperty interval=describe(INTERVAL),duration=describe(DURATION),size=describe(IMAGE_SIZE);
        if(!allows(interval,draft.periodSeconds)||!allows(duration,UNLIMITED))
            throw new IOException("Photo mode did not advertise the requested interval and unlimited duration");
        if(!draft.resolution.isEmpty()&&(size==null||!size.canSet(draft.resolution)))
            throw new IOException("Resolution not supported in photo mode");
        if(!draft.resolution.isEmpty())client.setProperty(size,draft.resolution);
        client.setProperty(interval,(long)draft.periodSeconds);
        client.setProperty(duration,UNLIMITED);
        mode=describe(MODE);
        if(!numeric(mode)||!isIdle(number(mode))||!allows(mode,PHOTO_TIMELAPSE))throw new IOException("Cannot safely enter photo time-lapse");
        // This is the only command which starts native repeated capture.
        // Leave the camera in its reported state even if the response is lost.
        try{client.setProperty(mode,PHOTO_TIMELAPSE);}
        catch(IOException e){throw new IOException("Start result uncertain. Check camera before retrying. "+e.getMessage(),e);}
    }
    void stop()throws IOException{
        PtpProperty mode=describe(MODE);
        if(!numeric(mode)||!info.supports(PtpIpClient.SET_PROP))throw new IOException("Remote stop is not available");
        if(number(mode)!=PHOTO_TIMELAPSE)throw new IOException("Camera is not reporting active photo time-lapse");
        long target=idlePhotoMode(mode);
        if(target<0)throw new IOException("Camera did not advertise a safe stop mode. Use its shutter.");
        client.setProperty(mode,target);
    }
    void takePhoto(CaptureRunner.Stop stop)throws Exception{
        State state=read();
        if(!state.canShoot)throw new IOException("Camera is busy or single-photo capture is not advertised");
        requireStorage();
        if(state.mode!=PHOTO)client.setProperty(describe(MODE),PHOTO);
        Set<Integer> before=jpegHandles();
        if(stop.stopped())throw new InterruptedIOException("Cancelled");
        client.triggerPhoto();
        long deadline=YiClient.now()+8000;
        while(!stop.stopped()&&YiClient.now()<deadline){
            Thread.sleep(400);
            Set<Integer> after=jpegHandles();
            after.removeAll(before);if(!after.isEmpty())return;
        }
        throw new IOException("Shutter command sent, but no new JPEG was verified. Check camera before retrying.");
    }
    /** One native shutter and a stable, newly reported JPEG size. */
    PhotoSizeSample measurePhoto(String requested,CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        State initial=read();
        if(!initial.canShoot||!info.supports(PtpIpClient.GET_OBJECT_INFO))
            throw new IOException("Stop capture and check camera before testing. JPEG metadata must be available.");
        requireStorage();
        PtpProperty originalMode=describe(MODE),originalSize=describe(IMAGE_SIZE);
        if(originalMode==null||originalSize==null||!(originalSize.current instanceof String))
            throw new IOException("Cannot verify or restore photo resolution.");
        String size=requested==null||requested.isEmpty()?(String)originalSize.current:requested;
        if(size.isEmpty()||!originalSize.canSet(size))throw new IOException("Selected photo resolution is not supported.");
        Set<Integer> existing=jpegHandles();
        boolean attempted=false;PhotoSizeSample result=null;Exception failure=null;
        try{
            if(stop.stopped())throw new InterruptedIOException("Test cancelled");
            attempted=true;
            if(initial.mode!=PHOTO)client.setProperty(originalMode,PHOTO);
            PtpProperty photoSize=describe(IMAGE_SIZE);
            if(photoSize==null||!photoSize.canSet(size))throw new IOException("Resolution not offered in photo mode.");
            client.setProperty(photoSize,size);
            if(!size.equals(client.property(photoSize)))throw new IOException("Photo resolution readback mismatch.");
            if(stop.stopped())throw new InterruptedIOException("Test cancelled");
            log.log("Taking one test JPEG at "+size);
            client.triggerPhoto();
            long deadline=YiClient.now()+15000;Integer previous=null;long previousBytes=-1;
            while(!stop.stopped()&&YiClient.now()<deadline){
                Thread.sleep(500);
                Set<Integer> after=jpegHandles();
                if(!after.containsAll(existing))throw new IOException("JPEG inventory changed during test.");
                after.removeAll(existing);
                if(after.size()>1)throw new IOException("More than one new JPEG appeared. Test is ambiguous.");
                if(after.isEmpty())continue;
                int handle=after.iterator().next();
                PtpIpClient.ObjectInfo image=client.objectInfo(handle);
                if(image.format!=0x3801||image.bytes<=0||!CameraMedia.validName(image.name)||
                    !"image/jpeg".equals(CameraMedia.mime(image.name)))continue;
                if(previous!=null&&previous==handle&&previousBytes==image.bytes){
                    result=new PhotoSizeSample(size,"",image.name,image.bytes,System.currentTimeMillis());break;
                }
                previous=handle;previousBytes=image.bytes;
            }
            if(result==null)throw new IOException("No new JPEG verified. Check camera before retrying.");
        }catch(Exception e){failure=e;}
        finally{
            if(attempted)try{
                PtpProperty mode=describe(MODE);
                if(!isIdle(number(mode)))throw new IOException("Camera is not idle");
                PtpProperty current=describe(IMAGE_SIZE);
                if(current==null)throw new IOException("Resolution unavailable");
                client.setProperty(current,originalSize.current);
                mode=describe(MODE);
                if(!mode.canSet(originalMode.current))throw new IOException("Previous mode not available");
                client.setProperty(mode,originalMode.current);
            }catch(Exception e){
                IOException warning=new IOException("Test settings were not restored. Check camera before retrying.",e);
                if(failure!=null)warning.addSuppressed(failure);failure=warning;
            }
        }
        if(failure!=null)throw failure;
        if(result==null)throw new IOException("No verified sample.");
        log.log(String.format(Locale.ROOT,"Measured JPEG: %,d bytes (%s)",result.bytes,result.filename));
        return result;
    }
    Set<Integer> jpegHandles()throws IOException{
        if(!info.supports(PtpIpClient.GET_HANDLES))throw new IOException("Camera does not advertise media inventory");
        Set<Integer> ids=new HashSet<>();
        for(int h:client.handles(0xffffffff,0x3801))ids.add(h);
        return ids;
    }
}
