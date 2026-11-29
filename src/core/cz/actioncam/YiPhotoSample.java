package cz.actioncam;

import java.io.*;
import java.util.*;

/** Finite one-photo experiment, not a phone-driven schedule.
 * Caller owns the session and has checked that no startup program is present. */
final class YiPhotoSample {
    private static Map<String,CameraMedia.Entry> inventory(YiClient client,CaptureRunner.Stop stop)throws Exception{
        Map<String,CameraMedia.Entry> entries=new LinkedHashMap<>();
        long deadline=YiClient.now()+12000;int folders=0;
        for(CameraMedia.Entry folder:CameraMedia.list(client,"")){
            if(stop.stopped())throw new InterruptedIOException("Test cancelled");
            if(++folders>128||YiClient.now()>deadline)throw new IOException("SD inventory too large to verify a new test photo safely.");
            for(CameraMedia.Entry e:CameraMedia.list(client,folder.name)){
                if(e.photo())entries.put(e.key(),e);
                if(entries.size()>50000)throw new IOException("SD inventory too large for photo test.");
            }
        }
        return entries;
    }
    static PhotoSizeSample run(YiClient client,Map<String,String> before,Map<String,List<String>> options,
                               String requested,CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        CameraMaintenance.requireIdle(before);
        CameraMaintenance.Card sd=CameraMaintenance.readCard(client,before,log);
        if(!sd.confirmedReady())throw new IOException("SD card not confirmed ready for a test photo.");
        String size=requested==null||requested.isEmpty()?before.get("photo_size"):requested;
        if(size==null||size.isEmpty())throw new IOException("Camera did not report its photo resolution.");
        if(!size.equals(before.get("photo_size"))&&!options.getOrDefault("photo_size",Collections.emptyList()).contains(size))
            throw new IOException("Selected resolution is not supported.");
        for(String key:Arrays.asList("system_mode","capture_mode","photo_size"))
            if(!before.containsKey(key))throw new IOException("Camera setting cannot be restored: "+key);
        Map<String,CameraMedia.Entry> existing=inventory(client,stop);
        boolean attempted=false,triggered=false,restored=false;
        Exception failure=null;
        PhotoSizeSample result=null;
        try{
            if(stop.stopped())throw new InterruptedIOException("Test cancelled");
            attempted=true;
            if(!"capture".equals(before.get("system_mode")))client.set("system_mode","capture");
            Map<String,String> current=client.settings();
            if(!"capture".equals(current.get("system_mode")))throw new IOException("Camera did not enter photo mode.");
            if(!"precise quality".equals(current.get("capture_mode")))client.set("capture_mode","precise quality");
            if(!size.equals(current.get("photo_size")))client.set("photo_size",size);
            current=client.settings();
            if(!"precise quality".equals(current.get("capture_mode"))||!size.equals(current.get("photo_size")))
                throw new IOException("Test resolution or single-shot mode was not verified.");
            String quality=current.getOrDefault("photo_quality","");
            if(stop.stopped())throw new InterruptedIOException("Test cancelled");
            triggered=true;
            log.log("Taking one test JPEG at "+size);
            client.command(769,null,null);
            // Never resend an uncertain shutter. Wait for a new file to settle.
            long deadline=YiClient.now()+20000;CameraMedia.Entry previous=null;
            while(YiClient.now()<deadline&&!stop.stopped()){
                client.pump(YiClient.now()+600);
                CameraMedia.Entry added=PhotoSizeSample.uniqueNew(existing,inventory(client,stop));
                if(added!=null&&added.sameFile(previous)){
                    try{CameraMaintenance.requireIdle(client.settings());}
                    catch(IOException busy){previous=added;continue;}
                    result=new PhotoSizeSample(size,quality,added.key(),added.bytes,System.currentTimeMillis());break;
                }
                previous=added;
            }
            if(result==null)throw new IOException("New test JPEG could not be verified. Check the SD card before retrying.");
        }catch(Exception e){failure=e;}
        finally{
            if(attempted)try{
                Map<String,String> current=client.settings();
                // Do not change settings in the middle of an uncertain capture.
                CameraMaintenance.requireIdle(current);
                List<String> keys=new ArrayList<>(Arrays.asList("photo_size","capture_mode","system_mode"));
                if(before.containsKey("photo_quality"))keys.add(1,"photo_quality");
                for(String key:keys){
                    if(!before.get(key).equals(current.get(key)))client.set(key,before.get(key));
                }
                Map<String,String> after=client.settings();
                for(String key:keys)
                    if(!before.get(key).equals(after.get(key)))throw new IOException("Restore mismatch: "+key);
                restored=true;
            }catch(Exception e){
                IOException warning=new IOException("Test settings were not restored. Check camera before retrying.",e);
                if(failure!=null)warning.addSuppressed(failure);failure=warning;
            }
        }
        if(failure!=null)throw failure;
        if(!triggered||!restored||result==null)throw new IOException("No verified sample.");
        log.log(String.format(Locale.ROOT,"Measured JPEG: %,d bytes (%s)",result.bytes,result.filename));
        return result;
    }
}
