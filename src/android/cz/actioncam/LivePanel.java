package cz.actioncam;

import android.content.*;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IVLCVout;

/** Inline live view. A single owner controls VLC and its Wi-Fi binding. */
final class LivePanel extends FrameLayout {
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final SurfaceView surface;
    private final TextView message;
    private LibVLC vlc;
    private MediaPlayer player;
    private Network bound,previous;
    private long generation=-1,deadline,retryAt;
    private int attempt;
    private int videoWidth=16,videoHeight=9,sarNum=1,sarDen=1;
    private boolean rendered,failed,external;
    private String url="";
    LivePanel(Context context,Ui ui){
        super(context);this.context=context;
        setBackgroundColor(0xff080a0c);
        surface=new SurfaceView(context);
        addView(surface,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        surface.setVisibility(INVISIBLE);
        message=ui.text("Connect to your Yi camera",16,Ui.MUTED,true);
        message.setGravity(Gravity.CENTER);message.setPadding(ui.dp(24),ui.dp(16),ui.dp(24),ui.dp(16));
        addView(message,new FrameLayout.LayoutParams(-1,-1));
        addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());
    }
    boolean failed(){return failed;}
    boolean rendering(){return rendered;}
    String url(){return url;}
    void showIdle(String text){
        if(player!=null||vlc!=null||bound!=null)release();
        generation=-1;attempt=0;failed=false;external=false;
        message.setText(text);message.setVisibility(VISIBLE);surface.setVisibility(INVISIBLE);
    }
    void update(long session,Network network,String host){
        if(network==null||host==null||host.isEmpty())return;
        if(generation!=session){
            release();generation=session;attempt=0;failed=false;retryAt=0;external=false;
        }
        url="rtsp://"+host+":554/live";
        if(external||failed)return;
        long now=SystemClock.elapsedRealtime();
        if(player==null&&now>=retryAt){start(network);return;}
        if(player!=null&&!rendered&&now>deadline)nextAttempt("No video received");
    }
    void retry(){
        release();attempt=0;failed=false;external=false;retryAt=0;
        message.setText("Opening live view…");message.setVisibility(VISIBLE);
    }
    void external(){
        release();external=true;message.setText("Playing in external VLC");message.setVisibility(VISIBLE);
    }
    void returned(){
        if(external){external=false;attempt=0;failed=false;retryAt=0;}
    }
    private void start(Network network){
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        previous=manager.getBoundNetworkForProcess();
        if(!manager.bindProcessToNetwork(network)){
            failed=true;message.setText("Cannot route video to camera Wi-Fi");message.setVisibility(VISIBLE);return;
        }
        bound=network;
        boolean tcp=attempt>=1,software=attempt>=2;
        rendered=false;deadline=SystemClock.elapsedRealtime()+9000;
        surface.setVisibility(VISIBLE);message.setVisibility(VISIBLE);
        message.setText(attempt==0?"Opening live view…":attempt==1?"Retrying with TCP…":"Retrying with software decoding…");
        try{
            vlc=new LibVLC(context,new ArrayList<>(Arrays.asList("--network-caching=350","--no-audio","--no-video-title-show")));
            player=new MediaPlayer(vlc);
            final MediaPlayer current=player;
            player.setEventListener(event->main.post(()->{
                if(player!=current)return;
                switch(event.type){
                    case MediaPlayer.Event.Vout:
                        if(event.getVoutCount()>0){rendered=true;message.setVisibility(INVISIBLE);}
                        break;
                    case MediaPlayer.Event.EncounteredError:nextAttempt("VLC playback error");break;
                    case MediaPlayer.Event.EndReached:nextAttempt("Stream ended");break;
                }
            }));
            IVLCVout out=player.getVLCVout();
            out.setVideoView(surface);
            out.attachViews((v,w,h,vw,vh,sn,sd)->main.post(()->{
                if(player!=current)return;
                videoWidth=vw>0?vw:w;videoHeight=vh>0?vh:h;sarNum=sn;sarDen=sd;fit();
            }));
            fit();
            Media media=new Media(vlc,Uri.parse(url));
            if(tcp)media.addOption(":rtsp-tcp");
            media.setHWDecoderEnabled(!software,false);
            media.addOption(":network-caching=350");
            player.setMedia(media);media.release();player.play();
        }catch(Exception|LinkageError e){nextAttempt("VLC: "+e.getClass().getSimpleName());}
    }
    private void nextAttempt(String reason){
        release();attempt++;
        if(attempt>=3){
            failed=true;message.setText("Live view unavailable\n"+reason);
        }else{
            retryAt=SystemClock.elapsedRealtime()+300;
            message.setText("Trying another video connection…");
        }
        message.setVisibility(VISIBLE);
    }
    private void fit(){
        int w=getWidth(),h=getHeight();
        if(w<=0||h<=0||videoWidth<=0||videoHeight<=0)return;
        double aspect=videoWidth*(double)Math.max(1,sarNum)/(videoHeight*(double)Math.max(1,sarDen));
        int sw=w,sh=(int)Math.round(w/aspect);
        if(sh>h){sh=h;sw=(int)Math.round(h*aspect);}
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)surface.getLayoutParams();
        if(p.width!=sw||p.height!=sh){p.width=sw;p.height=sh;p.gravity=Gravity.CENTER;surface.setLayoutParams(p);}
        if(player!=null)player.getVLCVout().setWindowSize(sw,sh);
    }
    void release(){
        MediaPlayer old=player;player=null;LibVLC lib=vlc;vlc=null;
        if(old!=null){
            try{old.setEventListener(null);old.stop();old.getVLCVout().detachViews();}catch(Exception|LinkageError ignored){}
            try{old.release();}catch(Exception|LinkageError ignored){}
        }
        if(lib!=null)try{lib.release();}catch(Exception|LinkageError ignored){}
        if(bound!=null){
            try{context.getSystemService(ConnectivityManager.class).bindProcessToNetwork(previous);}catch(Exception ignored){}
            bound=null;previous=null;
        }
        rendered=false;surface.setVisibility(INVISIBLE);
    }
}
