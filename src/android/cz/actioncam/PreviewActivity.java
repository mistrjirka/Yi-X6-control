package cz.actioncam;

import android.app.*;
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

public final class PreviewActivity extends Activity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Ui ui;
    private FrameLayout frame;
    private SurfaceView surface;
    private TextView status;
    private Button retry,external;
    private LibVLC vlc;
    private MediaPlayer player;
    private String url;
    private boolean started,rendered,active,externalPlayer,tcp,software;
    private Network previousNetwork,boundNetwork;
    private long requestedAt,playAt;
    private int videoWidth=16,videoHeight=9,sarNum=1,sarDen=1;

    private final Runnable tick=new Runnable(){@Override public void run(){
        if(!active)return;
        if(!CaptureService.running && SystemClock.elapsedRealtime()-requestedAt>1500) {
            stopPlayer();started=true;
            status.setText("Camera session ended. Check the activity log.");
            retry.setEnabled(false);external.setEnabled(false);
        } else if(CaptureService.previewReady) {
            url="rtsp://"+CaptureService.cameraHost+":554/live";
            external.setEnabled(true);
            if(!started&&!externalPlayer)play();
            if(started&&!externalPlayer&&!rendered&&SystemClock.elapsedRealtime()-playAt>15000) {
                stopPlayer();started=true;playAt=Long.MAX_VALUE/2;
                status.setText("No video received. Try the other transport or open in VLC.");
                retry.setEnabled(true);
            }
        }
        handler.postDelayed(this,250);
    }};
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);ui=new Ui(this);
        url=null;
        LinearLayout layout=ui.column();
        layout.setBackgroundColor(Ui.BG);
        setContentView(layout);ui.insets(layout,false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout top=ui.column();top.setPadding(ui.dp(20),ui.dp(12),ui.dp(20),ui.dp(12));
        ui.full(top,ui.text("Live view",24,Ui.INK,true));
        status=ui.text("Connecting to camera...",14,Ui.MUTED,false);
        ui.full(top,status);ui.full(layout,top);
        frame=new FrameLayout(this);frame.setBackgroundColor(0xff000000);
        surface=new SurfaceView(this);
        frame.addView(surface,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        layout.addView(frame,new LinearLayout.LayoutParams(-1,0,1f));
        frame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fitVideo());
        LinearLayout controls=ui.column();controls.setPadding(ui.dp(20),ui.dp(12),ui.dp(20),ui.dp(16));
        retry=ui.button("Retry over TCP",0,()->{
            externalPlayer=false;stopPlayer();
            if(tcp){tcp=false;software=true;}else tcp=true;
            retry.setText(tcp?"Retry with UDP / software":"Retry over TCP");
            started=false;rendered=false;play();
        });
        retry.setEnabled(false);ui.full(controls,retry);ui.gap(controls,8);
        external=ui.button("Open in VLC",0,()->{
            try {
                externalPlayer=true;stopPlayer();started=true;
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url),"video/*"));
                status.setText("External player open. Return and close live view when finished.");
            } catch(ActivityNotFoundException ex) {
                externalPlayer=false;started=true;retry.setEnabled(true);
                status.setText("No external player installed. VLC URL: "+url);
            }
        });
        external.setEnabled(false);ui.full(controls,external);ui.gap(controls,8);
        ui.full(controls,ui.button("Close live view",1,()->finish()));
        ui.full(layout,controls);
        requestedAt=SystemClock.elapsedRealtime();active=true;
        handler.post(tick);
    }
    private void fitVideo(){
        if(frame==null||surface==null)return;
        int w=frame.getWidth(),h=frame.getHeight();
        if(w<=0||h<=0||videoWidth<=0||videoHeight<=0)return;
        double aspect=videoWidth*(double)Math.max(1,sarNum)/(videoHeight*(double)Math.max(1,sarDen));
        int sw=w,sh=(int)Math.round(w/aspect);
        if(sh>h){sh=h;sw=(int)Math.round(h*aspect);}
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)surface.getLayoutParams();
        if(p.width!=sw||p.height!=sh){p.width=sw;p.height=sh;p.gravity=Gravity.CENTER;surface.setLayoutParams(p);}
        if(player!=null)player.getVLCVout().setWindowSize(sw,sh);
    }
    private void play() {
        Network network=CaptureService.previewNetwork;
        if(network==null)return;
        ConnectivityManager manager=getSystemService(ConnectivityManager.class);
        // VLC opens its own sockets. Bind this process only while preview is open.
        if(boundNetwork==null) {
            previousNetwork=manager.getBoundNetworkForProcess();
            if(!manager.bindProcessToNetwork(network)) {
                fail("Cannot route video to camera Wi-Fi.");return;
            }
            boundNetwork=network;
        }
        started=true;rendered=false;playAt=SystemClock.elapsedRealtime();
        retry.setEnabled(false);status.setText("Opening stream ("+(tcp?"TCP":"UDP")+")...");
        try {
            ArrayList<String> options=new ArrayList<>(Arrays.asList("--network-caching=500","--no-audio","--no-video-title-show"));
            vlc=new LibVLC(this,options);
            player=new MediaPlayer(vlc);
            final MediaPlayer current=player;
            player.setEventListener(event->handler.post(()->{
                if(!active||player!=current)return;
                switch(event.type){
                    case MediaPlayer.Event.Vout:
                        if(event.getVoutCount()>0){rendered=true;status.setText("Live view ("+(tcp?"TCP":"UDP")+")");}
                        break;
                    case MediaPlayer.Event.Playing:
                        status.setText(rendered?"Live view":"Receiving stream...");
                        retry.setEnabled(true);break;
                    case MediaPlayer.Event.EncounteredError:
                        fail("VLC could not play the stream. Retry or open in the external player.");break;
                    case MediaPlayer.Event.EndReached:
                        fail("Stream ended. Tap Retry.");break;
                }
            }));
            IVLCVout out=player.getVLCVout();
            out.setVideoView(surface);
            out.attachViews((v,w,h,vw,vh,sn,sd)->handler.post(()->{
                if(!active||player!=current)return;
                videoWidth=vw>0?vw:w;videoHeight=vh>0?vh:h;sarNum=sn;sarDen=sd;fitVideo();
            }));
            fitVideo();
            Media media=new Media(vlc,Uri.parse(url));
            if(tcp)media.addOption(":rtsp-tcp");
            if(software)media.setHWDecoderEnabled(false,false);
            else media.setHWDecoderEnabled(true,false);
            media.addOption(":network-caching=500");
            player.setMedia(media);media.release();player.play();
        }catch(Exception|LinkageError e){fail("VLC initialization failed: "+e.getClass().getSimpleName()+". Use the external player.");}
    }
    private void fail(String message){
        started=true;rendered=false;playAt=Long.MAX_VALUE/2;
        status.setText(message);retry.setEnabled(true);
    }
    private void stopPlayer(){
        MediaPlayer old=player;player=null;LibVLC oldVlc=vlc;vlc=null;
        if(old!=null){
            try{old.setEventListener(null);old.stop();old.getVLCVout().detachViews();}catch(Exception|LinkageError ignored){}
            try{old.release();}catch(Exception|LinkageError ignored){}
        }
        if(oldVlc!=null)try{oldVlc.release();}catch(Exception|LinkageError ignored){}
        rendered=false;
    }
    @Override protected void onDestroy() {
        active=false;handler.removeCallbacksAndMessages(null);stopPlayer();
        if(boundNetwork!=null){
            getSystemService(ConnectivityManager.class).bindProcessToNetwork(previousNetwork);boundNetwork=null;
        }
        if("PREVIEW".equals(CaptureService.mode))
            startService(new Intent(this,CaptureService.class).setAction("STOP"));
        super.onDestroy();
    }
}
