package cz.actioncam;

import android.content.*;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IVLCVout;

/** Single serialized native-video worker. Surface attachment and widget
 * state stay on the main thread; player creation, play and stop do not.
 * A lifecycle token discards callbacks from an old screen or stream. */
final class LivePanel extends FrameLayout {
    private static final ExecutorService VIDEO=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"camera-video");t.setDaemon(true);return t;
    });
    private static final class Session{
        final LibVLC vlc;final MediaPlayer player;
        Session(LibVLC vlc,MediaPlayer player){this.vlc=vlc;this.player=player;}
        void dispose(){
            try{player.stop();}catch(Exception|LinkageError ignored){}
            try{player.release();}catch(Exception|LinkageError ignored){}
            try{vlc.release();}catch(Exception|LinkageError ignored){}
        }
    }
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final SurfaceView surface;
    private final TextView message;
    private volatile Session current;
    private Network bound,previous;
    private long generation=-1,deadline,retryAt;
    private volatile long lifecycle;
    private int attempt;
    private int videoWidth=16,videoHeight=9,sarNum=1,sarDen=1;
    private boolean rendered,failed,external,preparing;
    private String url="";
    private CameraModel model=CameraModel.YI;
    LivePanel(Context context,Ui ui){
        super(context);this.context=context;
        setBackgroundColor(0xff080a0c);
        surface=new SurfaceView(context);addView(surface,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        surface.setVisibility(INVISIBLE);
        message=ui.text("Connect to your camera",16,Ui.MUTED,true);
        message.setGravity(Gravity.CENTER);message.setPadding(ui.dp(24),ui.dp(16),ui.dp(24),ui.dp(16));
        addView(message,new FrameLayout.LayoutParams(-1,-1));
        addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());
    }
    boolean failed(){return failed;}
    boolean rendering(){return rendered;}
    String url(){return url;}
    private void status(String text){
        if(!text.contentEquals(message.getText()))message.setText(text);
        message.setVisibility(VISIBLE);
    }
    void showIdle(String text){
        if(current!=null||preparing||bound!=null)release();
        generation=-1;attempt=0;failed=false;external=false;
        status(text);surface.setVisibility(INVISIBLE);
    }
    void update(long session,Network network,String host,CameraModel model){
        if(network==null||host==null||host.isEmpty())return;
        if(generation!=session){
            release();generation=session;attempt=0;failed=false;retryAt=0;external=false;
        }
        this.model=model;
        url=model.previewUrl(host,attempt);
        if(external||failed)return;
        long now=SystemClock.elapsedRealtime();
        if(preparing){
            if(now>deadline){release();failed=true;status("Video initialization timed out");}
            return;
        }
        if(current==null&&now>=retryAt){start(network);return;}
        if(current!=null&&!rendered&&now>deadline)nextAttempt("No video received");
    }
    void retry(){
        release();attempt=0;failed=false;external=false;retryAt=0;
        status("Opening live view…");
    }
    void external(){release();external=true;status("Playing in external VLC");}
    void returned(){if(external){external=false;attempt=0;failed=false;retryAt=0;}}
    private void start(Network network){
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        previous=manager.getBoundNetworkForProcess();
        if(!manager.bindProcessToNetwork(network)){
            failed=true;status("Cannot route video to camera Wi-Fi");return;
        }
        bound=network;
        final boolean tcp=model==CameraModel.YI?attempt>=1:attempt%2==1;
        final boolean software=model==CameraModel.LAMAX||attempt>=2;
        final long token=++lifecycle;
        final String stream=url;
        final Context app=context.getApplicationContext();
        preparing=true;rendered=false;deadline=SystemClock.elapsedRealtime()+15000;
        surface.setVisibility(VISIBLE);
        status(attempt==0?"Opening live view…":"Trying another video connection…");
        VIDEO.execute(()->{
            LibVLC vlc=null;MediaPlayer player=null;
            try{
                if(token!=lifecycle)return;
                vlc=new LibVLC(app,new ArrayList<>(Arrays.asList("--network-caching=350","--no-audio","--no-video-title-show")));
                player=new MediaPlayer(vlc);
                Media media=new Media(vlc,Uri.parse(stream));
                try{
                    if(tcp)media.addOption(":rtsp-tcp");
                    media.setHWDecoderEnabled(!software,false);media.addOption(":network-caching=350");
                    player.setMedia(media);
                }finally{media.release();}
                Session ready=new Session(vlc,player);
                if(token!=lifecycle){ready.dispose();return;}
                main.post(()->attach(token,ready));
            }catch(Exception|LinkageError e){
                if(player!=null)try{player.release();}catch(Exception|LinkageError ignored){}
                if(vlc!=null)try{vlc.release();}catch(Exception|LinkageError ignored){}
                main.post(()->{if(token==lifecycle)nextAttempt("VLC: "+e.getClass().getSimpleName());});
            }
        });
    }
    private void attach(long token,Session session){
        if(token!=lifecycle){VIDEO.execute(session::dispose);return;}
        preparing=false;current=session;deadline=SystemClock.elapsedRealtime()+9000;
        try{
            session.player.setEventListener(event->main.post(()->{
                if(current!=session||token!=lifecycle)return;
                switch(event.type){
                    case MediaPlayer.Event.Vout:
                        if(event.getVoutCount()>0){rendered=true;message.setVisibility(INVISIBLE);}
                        break;
                    case MediaPlayer.Event.EncounteredError:nextAttempt("VLC playback error");break;
                    case MediaPlayer.Event.EndReached:nextAttempt("Stream ended");break;
                }
            }));
            IVLCVout out=session.player.getVLCVout();out.setVideoView(surface);
            out.attachViews((v,w,h,vw,vh,sn,sd)->main.post(()->{
                if(current!=session||token!=lifecycle)return;
                videoWidth=vw>0?vw:w;videoHeight=vh>0?vh:h;sarNum=sn;sarDen=sd;fit();
            }));
            fit();
            VIDEO.execute(()->{
                if(token!=lifecycle||current!=session)return;
                try{session.player.play();}
                catch(Exception|LinkageError e){main.post(()->{if(token==lifecycle)nextAttempt("Playback failed");});}
            });
        }catch(Exception|LinkageError e){nextAttempt("Cannot attach video");}
    }
    private void nextAttempt(String reason){
        release();attempt++;
        if(attempt>=(model==CameraModel.LAMAX?6:3)){failed=true;status("Live view unavailable\n"+reason);}
        else{retryAt=SystemClock.elapsedRealtime()+300;status("Trying another video connection…");}
    }
    private void fit(){
        int w=getWidth(),h=getHeight();
        if(w<=0||h<=0||videoWidth<=0||videoHeight<=0)return;
        double aspect=videoWidth*(double)Math.max(1,sarNum)/(videoHeight*(double)Math.max(1,sarDen));
        int sw=w,sh=(int)Math.round(w/aspect);
        if(sh>h){sh=h;sw=(int)Math.round(h*aspect);}
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)surface.getLayoutParams();
        if(p.width!=sw||p.height!=sh){p.width=sw;p.height=sh;p.gravity=Gravity.CENTER;surface.setLayoutParams(p);}
        Session s=current;
        if(s!=null)s.player.getVLCVout().setWindowSize(sw,sh);
    }
    void release(){
        lifecycle++;preparing=false;
        Session old=current;current=null;
        if(old!=null){
            try{old.player.setEventListener(null);old.player.getVLCVout().detachViews();}catch(Exception|LinkageError ignored){}
            VIDEO.execute(old::dispose);
        }
        if(bound!=null){
            try{context.getSystemService(ConnectivityManager.class).bindProcessToNetwork(previous);}catch(Exception ignored){}
            bound=null;previous=null;
        }
        rendered=false;surface.setVisibility(INVISIBLE);
    }
}
