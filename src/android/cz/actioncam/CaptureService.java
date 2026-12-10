package cz.actioncam;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.net.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

public final class CaptureService extends Service {
    private static final String CHANNEL="capture";
    private static final int NOTICE=51;
    public static volatile boolean running=false;
    public static volatile long operationSerial=0,requestToken=0;
    public static volatile boolean stopping=false;
    public static volatile String mode="";
    public static volatile boolean previewReady=false;
    public static volatile long previewGeneration=0;
    public static volatile String captureError="";
    public static volatile Network previewNetwork=null;
    public static volatile String cameraHost="",cameraSource="";
    public static volatile int cameraPort=7878;
    public static volatile String wifiKey="";
    public static volatile String cameraName="Yi Action",battery="Not checked",card="Not checked",cardFree="";
    public static volatile String lastResult="No capture yet",lastError="",lastStatus="Ready to connect";
    public static volatile int groupsDone=0,photosDone=0;
    public static volatile boolean checked=false;
    public static volatile long nextGroupAt=0;
    private int periodMs=60000;
    private static final java.util.regex.Pattern RESULT=java.util.regex.Pattern.compile("^Group (\\d+): .*; (\\d+)/(\\d+) (.+)$");
    private static final ArrayDeque<String> messages=new ArrayDeque<>();
    private volatile boolean cancel;
    private Thread worker;
    private Network sessionNetwork;
    static volatile String formatResult="";
    public static boolean isFileAction(String action){
        return "LIST_FILES".equals(action)||"DOWNLOAD_FILES".equals(action)||"PREVIEW_FILE".equals(action)||"THUMBNAILS".equals(action)||FileTransfers.deleting(action);
    }
    public static synchronized String history() { return android.text.TextUtils.join("\n",messages); }
    private void log(String message) {
        if(message.startsWith("Connected:")){checked=true;lastError="";lastStatus="Camera connected";int i=message.indexOf(", hardware ");if(i>=0)cameraName=message.substring(i+11);}
        else if(message.startsWith("Battery/power: "))battery=message.substring(15);
        else if(message.startsWith("SD status: "))card=message.substring(11);
        else if(message.startsWith("SD free: "))cardFree=message.substring(9).split(" \\(")[0];
        else if(message.equals("SD ready"))card="Ready";
        else if(message.startsWith("SD WARNING: "))card=message.substring(12);
        else if(message.startsWith("FORMAT COMPLETE")){card="Ready";checked=true;lastResult="SD card formatted";}
        else if(message.startsWith("ERROR: ")){lastError=message.substring(7);lastStatus="Action failed";}
        else if(message.matches("Group \\d+ started")){lastStatus=message;nextGroupAt=SystemClock.elapsedRealtime()+periodMs;}
        else {
            java.util.regex.Matcher m=RESULT.matcher(message);
            if(m.matches()) {
                groupsDone=Integer.parseInt(m.group(1));int saved=Integer.parseInt(m.group(2)),wanted=Integer.parseInt(m.group(3));
                photosDone+=saved;lastResult=saved+" of "+wanted+" photos saved";
                if(saved!=wanted&&!cancel){lastError="Incomplete group. Check the log and timing method.";captureError=lastError;}
                lastStatus=lastResult;
            }
        }
        String line=new SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date())+"  "+message;
        synchronized(CaptureService.class) {
            messages.addLast(line); while(messages.size()>120) messages.removeFirst();
        }
        try {
            File file=new File(getFilesDir(),"capture.log");
            if(file.length()>512*1024) {
                File old=new File(getFilesDir(),"capture.previous.log");
                old.delete(); file.renameTo(old);
            }
            try(FileOutputStream out=new FileOutputStream(file,true)) {
                out.write((line+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch(IOException ignored) {}
    }
    private Notification notice(String detail) {
        Intent view=new Intent(this,MainActivity.class).putExtra("from_notification",true);
        PendingIntent open=PendingIntent.getActivity(this,0,view,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Intent halt=new Intent(this,CaptureService.class).setAction("STOP");
        PendingIntent stop=PendingIntent.getService(this,1,halt,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder=new Notification.Builder(this,CHANNEL)
            .setContentTitle("Action Camera Control").setContentText(detail)
            .setSmallIcon(android.R.drawable.ic_menu_camera).setOngoing(true)
            .setContentIntent(open);
        if(!"FORMAT".equals(mode)&&!"PROGRAM_INSTALL".equals(mode)&&!"PHOTO_SIZE_TEST".equals(mode)&&!LamaxBackend.accepts(mode))builder.addAction(new Notification.Action.Builder(
                android.R.drawable.ic_media_pause,"Stop",stop).build());
        return builder.build();
    }
    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Camera capture",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent==null) { stopSelf(); return START_NOT_STICKY; }
        if("STOP".equals(intent.getAction())) {
            if(LamaxBackend.accepts(mode)||"PHOTO_SIZE_TEST".equals(mode)){log("Wait for the camera command result.");return START_NOT_STICKY;}
            if("PROGRAM_INSTALL".equals(mode)){log("Wait for verified startup-file installation before disconnecting.");return START_NOT_STICKY;}
            if("FORMAT".equals(mode)){log("Formatting cannot be interrupted safely. Wait for the result.");return START_NOT_STICKY;}
            cancel=true; stopping=true;
            if(worker==null) {stopping=false;stopSelf();}
            else log("Stopping after current command...");
            return START_NOT_STICKY;
        }
        if(worker!=null) return START_NOT_STICKY;
        final CameraModel model=CameraModel.parse(intent.getStringExtra("camera_model"));
        final String action=intent.getAction();
        final String manualHost=intent.getStringExtra("host");
        final int manualPort=intent.getIntExtra("port",model.port);
        final boolean autoAddress=intent.getBooleanExtra("auto_address",true);
        final boolean format="FORMAT".equals(action),preview="PREVIEW".equals(action),files=isFileAction(action);
        final boolean nativeAction=LamaxBackend.accepts(action);
        final boolean program=YiProgramActions.accepts(action)||nativeAction;
        final boolean single="SINGLE".equals(action);
        // No Android-owned repeated capture schedules, including old intents.
        if(!format&&!preview&&!files&&!program&&!single&&!"PROBE".equals(action)){
            log("ERROR: Repeating capture must run on the camera. Use Schedule to install a camera program.");
            stopSelf();return START_NOT_STICKY;
        }
        final CapturePlan plan=single?new CapturePlan(1,500,60000,1,false):null;
        cancel=false;stopping=false;mode=action;
        requestToken=intent.getLongExtra("request_token",0);operationSerial++;running=true;
        periodMs=60000;
        if(format){formatResult="Formatting / checking SD card…";FileTransfers.invalidate();}
        if(files)FileTransfers.begin(action,requestToken);
        else {lastError="";lastStatus="Connecting";}
        sessionNetwork=null;
        if(single){captureError="";FileTransfers.invalidate();groupsDone=0;photosDone=0;lastResult="Waiting for capture";nextGroupAt=0;}
        previewReady=false;previewNetwork=null;
        if(preview)previewGeneration++;
        startForeground(NOTICE,notice(program?"Camera program / settings":format?"Formatting SD card":preview?"Live view active":files?
            ("LIST_FILES".equals(action)?"Reading SD card":"Transferring camera files"):plan==null?"Checking camera connection":"Camera capture active"));
        PowerManager.WakeLock wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"ActionCam:Capture");
        wake.setReferenceCounted(false);
        worker=new Thread(()->{
            try {
                wake.acquire();
                if(model==CameraModel.LAMAX){
                    if(format||FileTransfers.deleting(action)||"PROGRAM_INSTALL".equals(action)||"CAMERA_SETTING".equals(action)||CameraSounds.accepts(action))
                        throw new IOException("This camera operation is not supported on Lamax");
                    try(LamaxBackend.Connection c=LamaxBackend.connect(this,autoAddress?model.host:manualHost,
                            autoAddress?model.port:manualPort,()->cancel,this::log)){
                        String expected=intent.getStringExtra("expected_source");
                        if(expected!=null&&!expected.equals(c.source))throw new IOException("Camera changed. Read the camera again.");
                        if(!c.source.equals(cameraSource)){FileTransfers.invalidate();ProgramRepository.invalidate(model);}
                        cameraHost=c.host;cameraPort=c.port;cameraSource=c.source;
                        wifiKey=CameraDiscovery.key(this);cameraName=c.name;sessionNetwork=c.network;
                        checked=true;lastStatus="PTP/IP connected";
                        if(files){
                            try(MediaAccess reader=c.media()){
                                runFiles(reader,intent,c.source,()->cancel);
                            }
                        }else{
                            if("LAMAX_START".equals(action)){
                                int sec=intent.getIntExtra("program_period",20);
                                AutonomousProgram p=new AutonomousProgram(model,AutonomousProgram.Mode.CONTINUOUS,1,
                                    Math.multiplyExact(sec,1000),sec,intent.getStringExtra("resolution"),"");
                                c.camera.start(p);
                            }else if("LAMAX_STOP".equals(action))c.camera.stop();
                            else if("PHOTO_SIZE_TEST".equals(action)){
                                PhotoSizeSample sample=c.camera.measurePhoto(intent.getStringExtra("resolution"),()->cancel,this::log);
                                new PhotoSampleStore(this).save(model,c.source,sample);FileTransfers.invalidate();
                            }else if(single){
                                c.camera.takePhoto(()->cancel);photosDone=1;lastResult="1 photo saved";
                                FileTransfers.invalidate();
                            }
                            LamaxBackend.Status status=LamaxBackend.read(c,()->cancel,this::log);
                            battery=status.battery;card=status.free>=0?"Reported by PTP":"Not reported";
                            cardFree=status.free>=0?String.format(Locale.ROOT,"%.2f GB",status.free/1e9):"";
                            if(preview&&!cancel){
                                // RTSP only: do not switch camera mode or stop an active time-lapse.
                                previewNetwork=c.network;previewReady=true;
                                while(!cancel)Thread.sleep(150);
                            }
                        }
                    }
                }else try(CameraDiscovery.Connection connection=CameraDiscovery.resolve(this,autoAddress,manualHost,manualPort,()->cancel,this::log)){
                    if(cancel)throw new InterruptedIOException("Cancelled");
                    CameraDiscovery.Endpoint endpoint=connection.endpoint;
                    final String host=endpoint.host,source=endpoint.source();
                    final int port=endpoint.port;
                    String expected=intent.getStringExtra("expected_source");
                    if(expected!=null&&!source.equals(expected))throw new IOException("Camera changed. Read the camera again.");
                    if(!cameraSource.isEmpty()&&!cameraSource.equals(source)){
                        FileTransfers.invalidate();ProgramRepository.invalidate(CameraModel.YI);
                    }
                    cameraHost=host;cameraPort=port;cameraSource=source;
                    wifiKey=CameraDiscovery.key(this);sessionNetwork=endpoint.network;
                    if(preview)previewNetwork=endpoint.network;
                    checked=true;cameraName=connection.session.settings.getOrDefault("hw_version","Yi Action");
                    log("Camera connected at "+host+":"+port);
                    final CaptureRunner.Connector connector=connection.session;
                    if(nativeAction)throw new IOException("Native Lamax control is not a Yi operation");
                    if(program){
                        YiProgramActions.run(this,action,intent,connection.session,()->openDataSocket(endpoint.network,host),
                            source,()->cancel,this::log);
                    }else{
                        // Read-only file commands are allowed during autonomous capture.
                        // File transfers may use an existing server but never change mode in that case.
                        boolean startupPresent=false;
                        if(!"PROBE".equals(action)){
                            try{
                                startupPresent=connection.session.hasStartupFile(()->cancel);
                                if(startupPresent)ProgramRepository.markPresent(source);
                            }catch(YiClient.Rejected e){
                                if(!files)throw e;
                                startupPresent=true; // unknown: keep the file session read-only
                                log("Cannot check startup file; attempting read-only browsing without changing capture.");
                            }
                        }
                        if(startupPresent&&!files)
                            throw new IOException("Startup file present. Read Schedule. Power off and remove it before manual control.");
                        if(format){CameraMaintenance.format(connector,this::log);FileTransfers.invalidate();ProgramRepository.invalidate(model);formatResult="Formatted · no media listed by camera";}
                        else if(files){
                            try(MediaAccess reader=new YiMediaAccess(connector,sessionNetwork,host,startupPresent,this::log)){
                                runFiles(reader,intent,source,()->cancel);
                            }
                        }else if(preview)CameraMaintenance.preview(connector,this::log,()->cancel,()->previewReady=true);
                        else new CaptureRunner(connector,this::log,()->cancel).run(plan);
                    }
                }
                log(cancel?"Stopped":"Finished");
            } catch(Exception e) {
                if(format){formatResult="Format failed or not verified: "+e.getMessage();FileTransfers.invalidate();}
                if("PHOTO_SIZE_TEST".equals(action))PhotoSampleStore.failed(model,cameraSource,e.getMessage());
                if(CameraSounds.accepts(action))CameraSounds.failed(e.getMessage());
                else if(program||"PROBE".equals(action)||preview)ProgramRepository.failed(model,e.getMessage());
                CameraDiscovery.invalidate();
                if(e instanceof IOException && (e.getMessage()==null||e.getMessage().contains("Cannot connect")||e.getMessage().contains("No accessible Wi-Fi")||
                    e.getMessage().contains("Join the Yi")||e.getMessage().contains("Connect to Wi-Fi")||
                    e instanceof java.net.ConnectException||e instanceof java.net.SocketTimeoutException||
                    e instanceof java.io.EOFException))checked=false;
                if(cancel&&!files){log("Stopped");}
                else if(files){
                    if(cancel)FileTransfers.cancelled(action);
                    else FileTransfers.fail(action,e);
                    log("File operation: "+(cancel?"cancelled":e.getMessage()));
                }else if(intent.getBooleanExtra("automatic_probe",false)&&!ProgramRepository.get().protectedCamera()){
                    checked=false;lastStatus="Camera not found";lastError=e.getMessage()==null?"Camera not found":e.getMessage();log("Discovery: "+lastError);
                }else {if(plan!=null&&!cancel)captureError=e.getMessage()==null?"Capture failed":e.getMessage();log("ERROR: "+e.getMessage());}
            }
            finally {
                if(wake.isHeld()) wake.release();
                new Handler(Looper.getMainLooper()).post(()->{
                    if(files)FileTransfers.finish(action,requestToken);
                    worker=null;running=false;stopping=false;mode="";requestToken=0;previewReady=false;previewNetwork=null;nextGroupAt=0;
                    sessionNetwork=null;
                    stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();WifiAutoConnect.serviceFinished();
                });
            }
        },"camera-worker");
        worker.start();
        return START_NOT_STICKY;
    }
    private void runFiles(MediaAccess reader,Intent intent,String source,CaptureRunner.Stop stop)throws Exception{
        if("LIST_FILES".equals(intent.getAction()))
            FileTransfers.list(reader,intent.getStringExtra("folder"),source,intent.getBooleanExtra("latest_folder",false),stop,this::log);
        else if(FileTransfers.deleting(intent.getAction()))FileTransfers.delete(reader,intent,source,stop,this::log);
        else FileTransfers.transfer(this,reader,intent,"PREVIEW_FILE".equals(intent.getAction()),stop,this::log);
    }
    private static Socket openDataSocket(Network network,String host)throws IOException{
        Socket s=network.getSocketFactory().createSocket();
        try{s.connect(new InetSocketAddress(host,8787),3000);return s;}
        catch(IOException e){try{s.close();}catch(IOException ignored){}throw e;}
    }
    @Override public IBinder onBind(Intent intent) {return null;}
    @Override public void onDestroy() {cancel=true;super.onDestroy();}
}
