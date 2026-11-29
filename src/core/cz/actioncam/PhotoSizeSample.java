package cz.actioncam;

import java.io.IOException;
import java.util.*;

/** One real, newly created JPEG, measured from the camera's file metadata. */
final class PhotoSizeSample {
    final String resolution,quality,filename;
    final long bytes,timestamp;
    PhotoSizeSample(String resolution,String quality,String filename,long bytes,long timestamp){
        if(resolution==null||resolution.isEmpty()||filename==null||filename.isEmpty()||bytes<=0)
            throw new IllegalArgumentException("Invalid JPEG measurement");
        this.resolution=resolution;this.quality=quality==null?"":quality;
        this.filename=filename;this.bytes=bytes;this.timestamp=timestamp;
    }
    double megabytes(){return bytes/1000000.0;}
    boolean matches(String size,String quality){
        return resolution.equals(size)&&this.quality.equals(quality==null?"":quality);
    }
    /** A disappeared old file or multiple new JPEGs makes attribution ambiguous. */
    static CameraMedia.Entry uniqueNew(Map<String,CameraMedia.Entry> before,Map<String,CameraMedia.Entry> after)throws IOException{
        if(!after.keySet().containsAll(before.keySet()))throw new IOException("JPEG inventory changed during test.");
        CameraMedia.Entry result=null;
        for(Map.Entry<String,CameraMedia.Entry> e:after.entrySet()){
            if(before.containsKey(e.getKey()))continue;
            if(result!=null)throw new IOException("More than one new JPEG appeared. Test size is ambiguous.");
            result=e.getValue();
        }
        return result!=null&&result.bytes>0?result:null;
    }
}
