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
    static void invalidate(){
        entries=Collections.emptyList();folder="";loaded=false;source="";error="";status="Browse the camera SD card";revision++;
        preview=null;previewEntry=null;clearThumbnails();
    }
    static void begin(String action,long token){
        if(CameraOperationPolicy.thumbnail(action)){thumbnailStatus="Loading previews";return;}
        lastAction=action;
        error="";bytes=0;total=0;completed=0;preview=null;previewEntry=null;openUri=null;openMime="";
        status="LIST_FILES".equals(action)?"Reading SD card…":"PREVIEW_FILE".equals(action)?"Opening photo…":"Preparing download…";
    }
    static void fail(String action,Exception e){
        if(CameraOperationPolicy.thumbnail(action)){thumbnailStatus="";return;}
        error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();status="File operation failed";
    }
    static void cancelled(String action){
        if(CameraOperationPolicy.thumbnail(action)){thumbnailStatus="";return;}
        status="PREVIEW_FILE".equals(action)?"Preview cancelled":"DOWNLOAD_FILES".equals(action)?
            "Cancelled. "+completed+" files saved":"File loading cancelled";
    }
    static void finish(String action,long token){
        if(CameraOperationPolicy.thumbnail(action)){thumbnailStatus="";return;}
        completedToken=token;finished++;
    }
    static void list(CaptureRunner.Connector connector,String target,String resolvedSource,boolean newest,CaptureRunner.Sink log) throws Exception{
        if(!CameraMedia.validFolder(target))throw new IOException("Invalid folder");
        try(YiClient client=connector.openClient(m->{})){
            client.login();
            try{
                CameraMaintenance.requireIdle(client.settings());
                List<CameraMedia.Entry> result=CameraMedia.list(client,target);
                if(newest&&target.isEmpty()&&!result.isEmpty()){
                    target=result.get(0).name;result=CameraMedia.list(client,target);
                }
                if(!resolvedSource.equals(source))clearThumbnails();
                folder=target;entries=result;loaded=true;source=resolvedSource;revision++;
                status=result.size()+(target.isEmpty()?" folders":" media files");
                log.log("Listed "+status+" in DCIM"+(target.isEmpty()?"":"/"+target));
            }finally{try{client.command(258,null,null);}catch(Exception ignored){}}
        }
    }
    private static String size(long bytes){
        if(bytes<0)return "Unknown size";
        if(bytes>=1024L*1024*1024)return String.format(Locale.ROOT,"%.2f GB",bytes/(1024.0*1024*1024));
        if(bytes>=1024*1024)return String.format(Locale.ROOT,"%.1f MB",bytes/(1024.0*1024));
        return String.format(Locale.ROOT,"%.0f KB",bytes/1024.0);
    }
    static String sizeLabel(long bytes){return size(bytes);}
    static void transfer(Context context,CaptureRunner.Connector connector,java.util.function.Supplier<Network> network,
                         String host,int port,Intent request,boolean photoPreview,CaptureRunner.Stop stop,CaptureRunner.Sink log) throws Exception{
        boolean thumbs="THUMBNAILS".equals(request.getAction());
        String target=request.getStringExtra("folder");
        String[] names=request.getStringArrayExtra("names");
        long[] sizes=request.getLongArrayExtra("sizes");
        String[] dates=request.getStringArrayExtra("dates");
        if(!CameraMedia.validFolder(target)||target.isEmpty()||names==null||sizes==null||dates==null||
            names.length==0||names.length>1000||sizes.length!=names.length||dates.length!=names.length)
            throw new IOException("Invalid file selection");
        if(thumbs&&names.length>12)throw new IOException("Too many thumbnails requested");
        if(photoPreview&&names.length!=1)throw new IOException("Select one photo to preview");
        if(!thumbs&&!photoPreview&&Build.VERSION.SDK_INT<29)
            throw new IOException("Gallery downloads require Android 10 or later");
        try(YiClient client=connector.openClient(m->{})){
            client.login();
            boolean webStarted=false,changedPreview=false;
            try{
                Map<String,String> settings=client.settings();
                CameraMaintenance.requireIdle(settings);
                if(stop.stopped())throw new InterruptedIOException("Cancelled");
                Map<String,CameraMedia.Entry> found=new HashMap<>();
                for(CameraMedia.Entry e:CameraMedia.list(client,target))found.put(e.name,e);
                List<CameraMedia.Entry> selected=new ArrayList<>();
                Set<String> seen=new HashSet<>();
                for(int i=0;i<names.length;i++){
                    CameraMedia.Entry e=found.get(names[i]);
                    if(e==null||e.bytes!=sizes[i]||!e.date.equals(dates[i])||!seen.add(e.name))
                        throw new IOException("File selection changed. Refresh the folder first.");
                    if(e.bytes<=0&&!thumbs)throw new IOException("Invalid file size: "+e.name);
                    selected.add(e);
                }
                if(photoPreview&&(!selected.get(0).photo()||selected.get(0).bytes>32L*1024*1024))
                    throw new IOException("Preview supports JPEGs up to 32 MiB. Download this file instead.");
                if(stop.stopped())throw new InterruptedIOException("Transfer cancelled");
                Network wifi=network.get();if(wifi==null)throw new IOException("Camera Wi-Fi is not available");
                // On Yi firmware, enabling the viewfinder can be necessary to enable
                // the HTTP file server (the original desktop controller uses command 259).
                if("off".equals(settings.get("preview_status"))){
                    changedPreview=true;client.set("preview_status","on");
                }
                webStarted=true;
                client.command(259,null,"none_force",thumbs?3000:10000);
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
                            HttpURLConnection http=(HttpURLConnection)wifi.openConnection(CameraMedia.url(host,e));
                            byte[] prefix=PhotoHttp.prefix(http,96*1024,stop::stopped);
                            byte[] jpeg=JpegThumbnail.extract(prefix);
                            Bitmap image=null;
                            if(jpeg!=null){
                                BitmapFactory.Options options=new BitmapFactory.Options();
                                options.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,options);
                                if(options.outWidth>0&&options.outHeight>0){
                                    options.inSampleSize=1;
                                    while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>384)options.inSampleSize*=2;
                                    options.inJustDecodeBounds=false;image=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,options);
                                }
                            }
                            if(image!=null){thumbnails.put(key,image);thumbnailRevision++;available++;}
                        }catch(IOException ex){
                            if(stop.stopped())throw ex;
                            log.log("Thumbnail unavailable for "+e.name+": "+ex.getMessage());
                        }
                    }
                    log.log(available+" of "+selected.size()+" thumbnails available (JPEG prefixes only)");
                    return;
                }
                for(CameraMedia.Entry e:selected){
                    if(stop.stopped())throw new InterruptedIOException("Transfer cancelled");
                    status=(photoPreview?"Opening photo: ":"Downloading "+(completed+1)+"/"+selected.size()+": ")+e.name;
                    bytes=0;total=e.bytes;
                    HttpURLConnection http=(HttpURLConnection)wifi.openConnection(CameraMedia.url(host,e));
                    CameraMedia.Progress progress=(done,expected)->{bytes=done;total=expected;};
                    if(photoPreview){
                        File tmp=File.createTempFile("photo-preview-",".jpg",context.getCacheDir());
                        try{
                            try(OutputStream out=new FileOutputStream(tmp)){
                                PhotoHttp.transfer(http,e.bytes,out,stop::stopped,(n,t)->progress.update(n,t));
                            }
                            BitmapFactory.Options opts=new BitmapFactory.Options();
                            opts.inJustDecodeBounds=true;BitmapFactory.decodeFile(tmp.getAbsolutePath(),opts);
                            opts.inSampleSize=1;
                            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>2048)opts.inSampleSize*=2;
                            opts.inJustDecodeBounds=false;
                            Bitmap decoded=BitmapFactory.decodeFile(tmp.getAbsolutePath(),opts);
                            if(decoded==null)throw new IOException("Cannot decode the camera JPEG");
                            previewEntry=e;preview=decoded;completed=1;status="Photo preview ready";
                            int width=decoded.getWidth(),height=decoded.getHeight();
                            double scale=Math.min(1.0,384.0/Math.max(width,height));
                            Bitmap thumb=Bitmap.createScaledBitmap(decoded,Math.max(1,(int)(width*scale)),Math.max(1,(int)(height*scale)),true);
                            thumbnails.put(thumbnailKey(e),thumb);thumbnailRevision++;
                            log.log("Previewed "+e.name+" ("+e.bytes+" bytes)");
                        }finally{tmp.delete();}
                    }else{
                        Uri uri=save(context,http,e,stop,progress);
                        completed++;lastSavedUri=uri;lastSavedMime=e.mime;lastSavedName=e.name;
                        if(request.getBooleanExtra("open_after",false)&&selected.size()==1){openUri=uri;openMime=e.mime;}
                        log.log("Downloaded "+e.name+" ("+e.bytes+" bytes)");
                    }
                }
                if(!photoPreview)status=completed+(completed==1?" file saved to phone":" files saved to phone");
            }finally{
                if(webStarted)try{client.command(260,null,null);}catch(Exception e){log.log("File transfer preview stop: "+e.getMessage());}
                if(changedPreview)try{client.set("preview_status","off");}catch(Exception e){log.log("File transfer setting restore: "+e.getMessage());}
                try{client.command(258,null,null);}catch(Exception ignored){}
            }
        }
    }
    private static Uri save(Context context,HttpURLConnection http,CameraMedia.Entry entry,
                            CaptureRunner.Stop stop,CameraMedia.Progress progress) throws Exception{
        ContentResolver resolver=context.getContentResolver();
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,entry.name);
        values.put(MediaStore.MediaColumns.MIME_TYPE,entry.mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,(entry.photo()?Environment.DIRECTORY_PICTURES:Environment.DIRECTORY_MOVIES)+"/Action Camera/"+entry.folder);
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri collection=entry.photo()?MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY):
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri=resolver.insert(collection,values);
        if(uri==null){http.disconnect();throw new IOException("Cannot create file on phone");}
        boolean saved=false;
        try{
            try(OutputStream out=resolver.openOutputStream(uri,"w")){
                if(out==null)throw new IOException("Cannot open phone storage");
                CameraMedia.copy(http,entry,out,stop::stopped,progress);
            }
            if(stop.stopped())throw new InterruptedIOException("Transfer cancelled");
            ContentValues ready=new ContentValues();ready.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(resolver.update(uri,ready,null,null)!=1)throw new IOException("Cannot publish downloaded file");
            saved=true;return uri;
        }finally{
            http.disconnect();
            if(!saved)try{resolver.delete(uri,null,null);}catch(Exception ignored){}
        }
    }
}
