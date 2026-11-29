package cz.actioncam;

import android.content.Context;
import android.content.SharedPreferences;

/** Persist the last real measurement per camera. Keep failures separate from
 * previously valid samples. Only the camera worker writes measurements. */
final class PhotoSampleStore {
    static final class Result {
        final CameraModel model;final String source,error;final PhotoSizeSample sample;
        Result(CameraModel model,String source,PhotoSizeSample sample,String error){
            this.model=model;this.source=source;this.sample=sample;this.error=error;
        }
    }
    private static volatile Result lastAttempt;
    private final SharedPreferences prefs;
    PhotoSampleStore(Context context){prefs=context.getSharedPreferences("photo_samples",Context.MODE_PRIVATE);}
    Result load(CameraModel model){
        String key=model.name()+".";
        try{
            long bytes=prefs.getLong(key+"bytes",0);if(bytes<=0)return null;
            return new Result(model,prefs.getString(key+"source",""),
                new PhotoSizeSample(prefs.getString(key+"resolution",""),prefs.getString(key+"quality",""),
                    prefs.getString(key+"filename",""),bytes,prefs.getLong(key+"timestamp",0)),"");
        }catch(RuntimeException invalid){return null;}
    }
    void save(CameraModel model,String source,PhotoSizeSample sample){
        String key=model.name()+".";
        prefs.edit().putString(key+"source",source).putString(key+"resolution",sample.resolution)
            .putString(key+"quality",sample.quality).putString(key+"filename",sample.filename)
            .putLong(key+"bytes",sample.bytes).putLong(key+"timestamp",sample.timestamp).apply();
        lastAttempt=new Result(model,source,sample,"");
    }
    static Result lastAttempt(){return lastAttempt;}
    static void failed(CameraModel model,String source,String message){
        lastAttempt=new Result(model,source,null,message==null?"Photo-size test failed":message);
    }
}
