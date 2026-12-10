package cz.actioncam;

import android.content.*;
import android.graphics.*;
import android.net.*;
import android.os.*;
import android.provider.MediaStore;
import java.io.*;
import java.net.*;
import java.util.*;

final class FileTransfers {
    private FileTransfers(){}
    static volatile List<CameraMedia.Entry> entries=Collections.emptyList();
    static volatile String lastAction="",thumbnailStatus="";
    static volatile String folder="",status="Browse the camera SD card",error="";
    static volatile long revision=0,finished=0,bytes=0,total=0,thumbnailRevision=0,completedToken=0;
    private static final android.util.LruCache<String,Bitmap> thumbnails=new android.util.LruCache<String,Bitmap>(8*1024*1024){
        @Override protected int sizeOf(String key,Bitmap image){return image.getAllocationByteCount();}
    };
    static String thumbnailKey(CameraMedia.Entry e){return source+"|"+e.key()+"|"+e.bytes+"|"+e.date;}
    static Bitmap thumbnail(CameraMedia.Entry e){return thumbnails.get(thumbnailKey(e));}
    static void clearThumbnails(){thumbnails.evictAll();thumbnailRevision++;}
    static volatile Bitmap preview=null;
    static volatile CameraMedia.Entry previewEntry=null;
    static volatile Uri openUri=null,lastSavedUri=null;
    static volatile String openMime="",lastSavedMime="",lastSavedName="";
    static volatile boolean loaded=false;
    static volatile String source="";
    static int completed;
    static boolean deleting(String action){return "DELETE_FILES".equals(action)||"DELETE_ALL".equals(action);}
    static void clearListing(){
        entries=Collections.emptyList();loaded=false;source="";preview=null;previewEntry=null;
        clearThumbnails();revision++;
    }
    static void invalidate(){
        entries=Collections.emptyList();folder="";loaded=false;source="";error="";status="Browse the camera SD card";revision++;
        preview=null;previewEntry=null;clearThumbnails();
    }
    static void begin(String action,long token){
        if(CameraOperationPolicy.thumbnail(action)){thumbnailStatus="Loading previews";return;}
        lastAction=action;
        error="";bytes=0;total=0;completed=0;preview=null;previewEntry=null;openUri=null;openMime="";
        if("LIST_FILES".equals(action)||deleting(action))clearListing();
        status="LIST_FILES".equals(action)?"Reading SD card…":deleting(action)?"Checking camera files for deletion…":"PREVIEW_FILE".equals(action)?"Opening photo…":"Preparing download…";
    }
    static void fail(String action,Exception e){
        if(CameraOperationPolicy.thumbnail(action)){thumbnailStatus="";return;}
        error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
        status=deleting(action)?"Deletion incomplete · "+completed+" acknowledged. Refresh to check.":"File operation failed";
    }
    static void cancelled(String action){
        if(CameraOperationPolicy.thumbnail(action)){thumbnailStatus="";return;}
        status=deleting(action)?"Deletion cancelled · "+completed+" acknowledged. Refresh to check.":"PREVIEW_FILE".equals(action)?"Preview cancelled":"DOWNLOAD_FILES".equals(action)?
            "Cancelled. "+completed+" files saved":"File loading cancelled";
    }
    static void finish(String action,long token){
        if(CameraOperationPolicy.thumbnail(action)){thumbnailStatus="";return;}
        completedToken=token;finished++;
    }
    static void list(MediaAccess reader,String target,String resolvedSource,boolean newest,CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        if(!CameraMedia.validFolder(target))throw new IOException("Invalid folder");
        // Always start at the actual root, not a cursor left in a deleted folder.
        List<CameraMedia.Entry> root=reader.list("",stop);
        boolean exists=false;
        for(CameraMedia.Entry dir:root)if(dir.directory&&dir.name.equals(target)){exists=true;break;}
        if(!target.isEmpty()&&!exists)target="";
        if(newest&&target.isEmpty()&&!root.isEmpty())target=root.get(0).name;
        List<CameraMedia.Entry> result=target.isEmpty()?root:reader.list(target,stop);
        if(stop.stopped())throw new InterruptedIOException("Cancelled");
        clearThumbnails();
        folder=target;entries=Collections.unmodifiableList(new ArrayList<>(result));loaded=true;source=resolvedSource;revision++;
        status=result.size()+(target.isEmpty()?" folders":" media files");
        log.log("Listed "+status);
    }
    static void delete(MediaAccess reader,Intent request,String resolvedSource,CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        boolean all="DELETE_ALL".equals(request.getAction());
        String target=request.getStringExtra("folder");
        List<CameraMedia.Entry> wanted=new ArrayList<>();
        if(!all){
            String[] names=request.getStringArrayExtra("names"),dates=request.getStringArrayExtra("dates");
            long[] sizes=request.getLongArrayExtra("sizes"),handles=request.getLongArrayExtra("handles");
            if(!CameraMedia.validFolder(target)||target.isEmpty()||names==null||dates==null||sizes==null||handles==null||
                names.length==0||names.length>1000||dates.length!=names.length||sizes.length!=names.length||handles.length!=names.length)
                throw new IOException("Invalid selection");
            for(int i=0;i<names.length;i++){
                if(handles[i]!=-1||!CameraMedia.validName(names[i])||CameraMedia.mime(names[i])==null)
                    throw new IOException("Invalid media selection");
                wanted.add(new CameraMedia.Entry(target,names[i],dates[i],sizes[i],false));
            }
        }
        reader.delete(target,wanted,all,stop,name->{completed++;status="Deleted (acknowledged) "+completed+": "+name;log.log(status);});
        list(reader,all?"":target,resolvedSource,false,stop,log);
        status=completed+" files deleted; camera listing refreshed";
        log.log(status);
    }
    private static String size(long bytes){
        if(bytes<0)return "Unknown size";
        if(bytes>=1024L*1024*1024)return String.format(Locale.ROOT,"%.2f GB",bytes/(1024.0*1024*1024));
        if(bytes>=1024*1024)return String.format(Locale.ROOT,"%.1f MB",bytes/(1024.0*1024));
        return String.format(Locale.ROOT,"%.0f KB",bytes/1024.0);
    }
    static String sizeLabel(long bytes){return size(bytes);}
    static void transfer(Context context,MediaAccess reader,Intent request,boolean photoPreview,
                         CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        boolean thumbs="THUMBNAILS".equals(request.getAction());
        String target=request.getStringExtra("folder");
        String[] names=request.getStringArrayExtra("names"),dates=request.getStringArrayExtra("dates");
        long[] sizes=request.getLongArrayExtra("sizes"),handles=request.getLongArrayExtra("handles");
        if(!CameraMedia.validFolder(target)||target.isEmpty()||names==null||sizes==null||dates==null||handles==null||
            names.length==0||names.length>1000||sizes.length!=names.length||dates.length!=names.length||handles.length!=names.length)
            throw new IOException("Invalid file selection");
        if(thumbs&&names.length>12)throw new IOException("Too many thumbnails requested");
        if(photoPreview&&names.length!=1)throw new IOException("Select one photo to preview");
        if(!thumbs&&!photoPreview&&Build.VERSION.SDK_INT<29)throw new IOException("Gallery downloads require Android 10 or later");
        Map<String,CameraMedia.Entry> found=new HashMap<>();
        for(CameraMedia.Entry e:reader.candidates(target,handles,stop))found.put(e.key(),e);
        List<CameraMedia.Entry> selected=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<names.length;i++){
            String key=handles[i]>=0?"ptp:"+handles[i]:target+"/"+names[i];
            CameraMedia.Entry e=found.get(key);
            if(e==null||!e.name.equals(names[i])||e.handle!=handles[i]||e.bytes!=sizes[i]||!e.date.equals(dates[i])||!seen.add(key))
                throw new IOException("File selection changed. Refresh files first.");
            if(e.bytes<=0&&!thumbs)throw new IOException("Invalid file size: "+e.name);
            selected.add(e);
        }
        if(photoPreview&&(!selected.get(0).photo()||selected.get(0).bytes>32L*1024*1024))
            throw new IOException("Preview supports JPEGs up to 32 MiB. Download this file instead.");
        if(stop.stopped())throw new InterruptedIOException("Cancelled");
        reader.prepare(thumbs,stop);
        if(thumbs){
            int available=0,attempted=0;long deadline=YiClient.now()+10000;
            for(CameraMedia.Entry e:selected){
                if(stop.stopped())throw new InterruptedIOException("Preview loading cancelled");
                if(YiClient.now()>=deadline)break;
                if(!e.photo())continue;
                String key=thumbnailKey(e);
                if(thumbnails.get(key)!=null){available++;continue;}
                thumbnailStatus="Loading previews "+(++attempted)+"/"+selected.size();
                try{
                    byte[] jpeg=reader.thumbnail(e,stop);
                    Bitmap image=decodeThumbnail(jpeg);
                    if(image!=null){thumbnails.put(key,image);thumbnailRevision++;available++;}
                }catch(IOException ex){
                    if(stop.stopped())throw ex;
                    log.log("Thumbnail unavailable for "+e.name+": "+ex.getMessage());
                }
            }
            log.log(available+" of "+selected.size()+" thumbnails available");
            return;
        }
        for(CameraMedia.Entry e:selected){
            if(stop.stopped())throw new InterruptedIOException("Transfer cancelled");
            status=(photoPreview?"Opening photo: ":"Downloading "+(completed+1)+"/"+selected.size()+": ")+e.name;
            bytes=0;total=e.bytes;
            CameraMedia.Progress progress=(done,expected)->{bytes=done;total=expected;};
            if(photoPreview){
                File tmp=File.createTempFile("photo-preview-",".jpg",context.getCacheDir());
                try{
                    try(OutputStream out=new FileOutputStream(tmp)){reader.copy(e,out,true,stop,progress);}
                    if(stop.stopped())throw new InterruptedIOException("Preview cancelled");
                    BitmapFactory.Options opts=new BitmapFactory.Options();
                    opts.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getAbsolutePath(),opts);
                    if(opts.outWidth<=0||opts.outHeight<=0)throw new IOException("Invalid JPEG");
                    opts.inSampleSize=1;
                    while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>2048)opts.inSampleSize*=2;
                    opts.inJustDecodeBounds=false;
                    Bitmap decoded=BitmapFactory.decodeFile(tmp.getAbsolutePath(),opts);
                    if(decoded==null)throw new IOException("Cannot decode the camera JPEG");
                    previewEntry=e;preview=decoded;completed=1;status="Photo preview ready";
                    double scale=Math.min(1.0,384.0/Math.max(decoded.getWidth(),decoded.getHeight()));
                    Bitmap thumb=Bitmap.createScaledBitmap(decoded,Math.max(1,(int)(decoded.getWidth()*scale)),
                        Math.max(1,(int)(decoded.getHeight()*scale)),true);
                    thumbnails.put(thumbnailKey(e),thumb);thumbnailRevision++;
                    log.log("Previewed "+e.name);
                }finally{tmp.delete();}
            }else{
                Uri uri=save(context,reader,e,stop,progress);
                completed++;lastSavedUri=uri;lastSavedMime=e.mime;lastSavedName=e.name;
                if(request.getBooleanExtra("open_after",false)&&selected.size()==1){openUri=uri;openMime=e.mime;}
                log.log("Downloaded "+e.name+" ("+e.bytes+" bytes)");
            }
        }
        if(!photoPreview)status=completed+(completed==1?" file saved to phone":" files saved to phone");
    }
    private static Bitmap decodeThumbnail(byte[] jpeg){
        if(jpeg==null||jpeg.length<2||(jpeg[0]&255)!=255||(jpeg[1]&255)!=216)return null;
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,options);
        if(options.outWidth<=0||options.outHeight<=0)return null;
        options.inSampleSize=1;
        while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>384)options.inSampleSize*=2;
        options.inJustDecodeBounds=false;return BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,options);
    }
    private static Uri save(Context context,MediaAccess reader,CameraMedia.Entry entry,
                            CaptureRunner.Stop stop,CameraMedia.Progress progress) throws Exception{
        ContentResolver resolver=context.getContentResolver();
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,entry.name);
        values.put(MediaStore.MediaColumns.MIME_TYPE,entry.mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,(entry.photo()?Environment.DIRECTORY_PICTURES:Environment.DIRECTORY_MOVIES)+"/Action Camera/"+(entry.handle>=0?"Lamax":entry.folder));
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri collection=entry.photo()?MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY):
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri=resolver.insert(collection,values);
        if(uri==null)throw new IOException("Cannot create file on phone");
        boolean saved=false;
        try{
            try(OutputStream out=resolver.openOutputStream(uri,"w")){
                if(out==null)throw new IOException("Cannot open phone storage");
                reader.copy(entry,out,false,stop,progress);
            }
            if(stop.stopped())throw new InterruptedIOException("Transfer cancelled");
            ContentValues ready=new ContentValues();ready.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(resolver.update(uri,ready,null,null)!=1)throw new IOException("Cannot publish downloaded file");
            saved=true;return uri;
        }finally{
            if(!saved)try{resolver.delete(uri,null,null);}catch(Exception ignored){}
        }
    }
}
