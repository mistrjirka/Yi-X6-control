package cz.actioncam;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.*;
import android.net.*;
import android.graphics.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class MainActivity extends Activity {
    private Ui ui;
    private WifiAutoConnect wifi;
    private TextView wifiStatus;
    private Button wifiSetup,wifiNow;
    private boolean wifiAttempted,wifiPermissionPending;
    private long backgroundAt;
    private static final int WIFI_PERMISSION=51;
    private SharedPreferences prefs;
    private LinearLayout shell,content,nav;
    private View[] pages=new View[4];
    private Button[] navButtons=new Button[4];
    private NavGlyph[] glyphs=new NavGlyph[4];
    private int selected=0;
    private TextView screenTitle,headerStatus,cameraStatus,batteryStatus,sdStatus,sdDetail,homeStats,homeResult,logView,liveStatus,version;
    private CameraModel cameraModel=CameraModel.YI;
    private ProgramPanel programPanel;
    private Spinner modelPicker;
    private Button cameraSettings,cameraSounds;
    private TextView cameraSoundDetail,formatDetail;
    private EditText host,port;
    private Switch autoAddress;
    private Button probe,single,format,preview,externalVideo;
    private LivePanel livePanel;
    private LinearLayout videoActions;
    private boolean previewWanted=true,externalPlayback=false,photosNeedLoad=false,programNeedRead=false;
    private String startingAction="",previousMode="";
    private long startingAt,previewRetryAfter,startingSerial,startingToken,cancelStartingToken=-1;
    private Intent queuedAction;
    private LinearLayout manualAddress;
    private FilesPanel filesPanel;
    private boolean discoveryPending,initialized,resumed;
    private long discoveryRequestedAt,lastProbeAt=-30000,lastObservationAt=-30000;
    private String lastProbeKey=null,lastObservedKey=null;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final List<View> locked=new ArrayList<>();

    private TextView label(LinearLayout p,String text,int sp,int color,boolean bold){
        TextView t=ui.text(text,sp,color,bold);ui.full(p,t);return t;
    }
    private void section(LinearLayout p,String text){ui.gap(p,20);label(p,text,19,Ui.INK,true);ui.gap(p,8);}
    private Button action(LinearLayout p,String text,int style,Runnable r,boolean lock){
        Button b=ui.button(text,style,r);ui.full(p,b);if(lock)locked.add(b);return b;
    }
    private EditText input(LinearLayout p,String name,String value,int type) {
        TextView l=label(p,name,13,Ui.MUTED,true);ui.gap(p,4);
        EditText e=ui.field(value,type);e.setId(View.generateViewId());l.setLabelFor(e.getId());
        ui.full(p,e);locked.add(e);return e;
    }
    private LinearLayout newPage(int index){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setClipToPadding(false);
        LinearLayout centering=ui.column();centering.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        centering.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(24));
        LinearLayout body=ui.column();
        // Keep forms readable on wide phones and tablets without stretching controls across the screen.
        int max=ui.dp(560),width=getResources().getDisplayMetrics().widthPixels-ui.dp(40);
        centering.addView(body,new LinearLayout.LayoutParams(Math.min(max,Math.max(ui.dp(220),width)),-2));
        centering.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int available=r-l-centering.getPaddingLeft()-centering.getPaddingRight();
            if(available>0) {
                int desired=Math.min(max,available);
                android.view.ViewGroup.LayoutParams lp=body.getLayoutParams();
                if(lp.width!=desired){lp.width=desired;body.setLayoutParams(lp);}
            }
        });
        scroll.addView(centering,new ScrollView.LayoutParams(-1,-2));pages[index]=scroll;
        content.addView(scroll,new LinearLayout.LayoutParams(-1,-1));scroll.setVisibility(View.GONE);
        return body;
    }
    private LinearLayout fieldColumn(LinearLayout row,boolean first){
        LinearLayout c=ui.column();ui.half(row,c,first);return c;
    }
    private static final String[] TAB_NAMES={"Camera","Schedule","Photos","Settings"};
    private boolean previewActive(){return CaptureService.running&&"PREVIEW".equals(CaptureService.mode);}
    private boolean busy(){return CaptureService.running||!startingAction.isEmpty()||discoveryPending;}
    private String activeAction(){return CaptureService.running?CaptureService.mode:startingAction;}
    private boolean activeCancelled(){return CaptureService.stopping||(!startingAction.isEmpty()&&cancelStartingToken==startingToken);}
    boolean galleryBusy(){return discoveryPending||CameraOperationPolicy.blocksGallery(activeAction(),activeCancelled(),queuedAction!=null);}
    boolean thumbnailsLoading(){return CameraOperationPolicy.thumbnail(activeAction());}
    boolean cameraActionPending(){return !startingAction.isEmpty()||queuedAction!=null||discoveryPending;}
    boolean fileRequestPending(){return CaptureService.isFileAction(startingAction)||
        (queuedAction!=null&&CaptureService.isFileAction(queuedAction.getAction()));}
    boolean requestWaiting(long token){
        return (queuedAction!=null&&queuedAction.getLongExtra("request_token",-1)==token)||
            (!startingAction.isEmpty()&&startingToken==token);
    }
    String pendingFileAction(){
        return queuedAction!=null&&CaptureService.isFileAction(queuedAction.getAction())?queuedAction.getAction():
            CaptureService.isFileAction(startingAction)?startingAction:"";
    }
    boolean requestFileAction(Intent request){
        return requestAction(request);
    }
    void cancelFileRequest(long token){
        if(queuedAction!=null&&queuedAction.getLongExtra("request_token",-1)==token)queuedAction=null;
        if(!startingAction.isEmpty()&&startingToken==token)cancelStartingToken=token;
        if(CaptureService.running&&CaptureService.requestToken==token&&!CaptureService.stopping)stopAction();
    }
    void cancelThumbnails(){
        if("THUMBNAILS".equals(startingAction))cancelStartingToken=startingToken;
        if(CaptureService.running&&"THUMBNAILS".equals(CaptureService.mode)&&!CaptureService.stopping)stopAction();
    }
    private void choosePage(int index){
        if(index<0||index>=pages.length)return;
        if(index!=0)pauseLive();
        if(selected==2&&index!=2&&filesPanel!=null)filesPanel.closed();
        if(index==0&&selected!=0){previewWanted=true;previewRetryAfter=0;}
        if(index==2)photosNeedLoad=true;
        if(index==1&&selected!=1)programNeedRead=true;
        selected=index;
        screenTitle.setText(TAB_NAMES[index]);
        for(int i=0;i<pages.length;i++){
            pages[i].setVisibility(i==index?View.VISIBLE:View.GONE);
            boolean active=i==index;
            navButtons[i].setSelected(active);
            navButtons[i].setTextColor(active?Ui.ACCENT:Ui.MUTED);
            glyphs[i].color(active?Ui.ACCENT:Ui.MUTED);
            navButtons[i].setBackground(ui.shape(active?Ui.SURFACE:Ui.BG,12));
        }
    }
    private void pauseLive(){
        if(livePanel!=null)livePanel.showIdle("Live view paused");
        if("PREVIEW".equals(startingAction))cancelStartingToken=startingToken;
        if(previewActive()&&!CaptureService.stopping)stopAction();
    }
    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        ui=new Ui(this);prefs=getSharedPreferences("settings",MODE_PRIVATE);wifi=WifiAutoConnect.get(this);
        // Old releases defaulted to single-shot commands. Migrate that default to
        // native timing once; future explicit choices are preserved.
        if(!prefs.getBoolean("native_default_v3",false)) {
            prefs.edit().putInt("method",1).putBoolean("native_default_v3",true)
                .putBoolean("auto_start",false).putBoolean("native_auto_consent",false).apply();
        }
        cameraModel=CameraModel.parse(prefs.getString("camera_model","YI"));
        if(ProgramRepository.get().model!=cameraModel)ProgramRepository.invalidate(cameraModel);
        prefs.edit().putBoolean("auto_start",false).putBoolean("native_auto_consent",false).apply();
        getWindow().setStatusBarColor(Ui.BG);getWindow().setNavigationBarColor(Ui.BG);
        shell=ui.column();shell.setBackgroundColor(Ui.BG);
        setContentView(shell);ui.insets(shell,false);
        LinearLayout top=ui.column();top.setPadding(ui.dp(20),ui.dp(10),ui.dp(20),ui.dp(10));
        screenTitle=label(top,"Camera",26,Ui.INK,true);
        headerStatus=label(top,"Connect to your Yi camera",13,Ui.MUTED,false);
        ui.full(shell,top);content=ui.column();
        shell.addView(content,new LinearLayout.LayoutParams(-1,0,1f));
        buildHome();
        programPanel=new ProgramPanel(this,ui);pages[1]=programPanel;
        content.addView(programPanel,new LinearLayout.LayoutParams(-1,-1));programPanel.setVisibility(View.GONE);
        buildCamera(newPage(3));
        filesPanel=new FilesPanel(this,ui,this::fileRequest);
        pages[2]=filesPanel;content.addView(filesPanel,new LinearLayout.LayoutParams(-1,-1));
        filesPanel.setVisibility(View.GONE);
        ui.line(shell);
        nav=ui.row();nav.setPadding(ui.dp(8),ui.dp(5),ui.dp(8),ui.dp(5));
        for(int i=0;i<TAB_NAMES.length;i++){
            final int index=i;
            Button b=ui.button(TAB_NAMES[i],0,()->choosePage(index));
            b.setTextSize(12);b.setPadding(ui.dp(2),ui.dp(7),ui.dp(2),ui.dp(6));b.setMinHeight(ui.dp(64));b.setMinimumHeight(ui.dp(64));
            b.setGravity(Gravity.CENTER);b.setCompoundDrawablePadding(ui.dp(4));
            glyphs[i]=new NavGlyph(i,Ui.MUTED,ui.dp(23));
            b.setCompoundDrawables(null,glyphs[i],null,null);
            b.setContentDescription(TAB_NAMES[i]);
            navButtons[i]=b;LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,-2,1);
            if(i<TAB_NAMES.length-1)pp.rightMargin=ui.dp(4);nav.addView(b,pp);
        }
        ui.full(shell,nav);
        if(bundle!=null)selected=bundle.getInt("page",0);
        choosePage(Math.max(0,Math.min(3,selected)));
        initialized=true;
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},12);
    }
    private void buildHome(){
        LinearLayout p=ui.column();p.setPadding(ui.dp(16),0,ui.dp(16),ui.dp(10));
        homeStats=label(p,"Battery —     SD card —",14,Ui.MUTED,false);ui.gap(p,10);
        livePanel=new LivePanel(this,ui);
        p.addView(livePanel,new LinearLayout.LayoutParams(-1,0,1f));
        ui.gap(p,10);
        liveStatus=label(p,"Waiting for camera",14,Ui.MUTED,false);
        homeResult=label(p,"",13,Ui.MUTED,false);homeResult.setVisibility(View.GONE);
        ui.gap(p,10);
        single=action(p,"Connect camera",1,()->homeAction(),false);
        videoActions=ui.row();
        preview=ui.button("Retry video",0,()->{
            if(previewActive())livePanel.retry();
            else {previewWanted=true;previewRetryAfter=0;launch("PREVIEW");}
        });
        externalVideo=ui.button("Open in VLC",0,()->openExternalVideo());
        ui.half(videoActions,preview,true);ui.half(videoActions,externalVideo,false);
        ui.gap(p,6);ui.full(p,videoActions);videoActions.setVisibility(View.GONE);
        pages[0]=p;content.addView(p,new LinearLayout.LayoutParams(-1,-1));
    }
    private void buildCamera(LinearLayout p){
        LinearLayout card=p;
        label(card,"Camera model",13,Ui.MUTED,true);
        modelPicker=new Spinner(this);
        ArrayAdapter<String> modelAdapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,
            Arrays.asList("Xiaomi Yi","Lamax Action X6 (experimental)"));
        modelAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        modelPicker.setAdapter(modelAdapter);modelPicker.setMinimumHeight(ui.dp(48));
        modelPicker.setSelection(cameraModel==CameraModel.YI?0:1,false);ui.full(card,modelPicker);locked.add(modelPicker);
        modelPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> v){}
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
                CameraModel next=position==0?CameraModel.YI:CameraModel.LAMAX;
                if(initialized&&next!=cameraModel&&!busy())switchModel(next);
            }
        });
        ui.gap(card,12);
        cameraStatus=label(card,"Not connected",18,Ui.INK,true);
        ui.gap(card,8);
        batteryStatus=label(card,"Battery: not checked",15,Ui.MUTED,false);
        sdStatus=label(card,"SD card: not checked",15,Ui.MUTED,false);
        sdDetail=label(card,"",13,Ui.MUTED,false);
        ui.gap(card,12);
        probe=action(card,"Check connection",0,()->launch("PROBE"),true);
        section(p,"Connection");
        action(p,"Open Wi-Fi settings",0,()->startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)),false);
        ui.gap(p,12);ui.line(p);ui.gap(p,12);
        LinearLayout wifiCard=p;
        label(wifiCard,"Wi-Fi auto-connect",17,Ui.INK,true);
        wifiStatus=label(wifiCard,"Not configured",13,Ui.MUTED,false);
        ui.gap(wifiCard,8);
        wifiSetup=action(wifiCard,"Set up auto-connect",0,()->setupWifi(),true);
        ui.gap(wifiCard,6);
        wifiNow=action(wifiCard,"Connect now",1,()->{
            if(wifi.connecting()||wifi.connected()){wifiAttempted=true;wifi.cancel();}
            else beginWifi(true);
        },false);
        if(!WifiAutoConnect.supported()){
            wifiSetup.setVisibility(View.GONE);wifiNow.setVisibility(View.GONE);
            wifiStatus.setText("Automatic hotspot connection requires Android 10 or later.");
        }
        ui.gap(p,8);
        ui.gap(p,6);
        LinearLayout address=ui.column();address.setVisibility(View.GONE);
        action(p,"Advanced connection",0,()->address.setVisibility(address.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE),false);
        ui.full(p,address);ui.gap(address,8);
        autoAddress=new Switch(this);autoAddress.setText("Use default camera address");
        autoAddress.setTextColor(Ui.INK);autoAddress.setMinHeight(ui.dp(52));autoAddress.setChecked(prefs.getBoolean(addressKey("auto_address"),true));
        ui.full(address,autoAddress);locked.add(autoAddress);
        manualAddress=ui.column();ui.full(address,manualAddress);
        host=input(manualAddress,"Manual IP address",prefs.getString(addressKey("host"),cameraModel.host),
            InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        ui.gap(manualAddress,8);port=input(manualAddress,"Control port",prefs.getString(addressKey("port"),Integer.toString(cameraModel.port)),InputType.TYPE_CLASS_NUMBER);
        ui.gap(manualAddress,8);action(manualAddress,"Save manual address",0,()->launch("SAVE_ADDRESS"),true);
        manualAddress.setVisibility(autoAddress.isChecked()?View.GONE:View.VISIBLE);
        autoAddress.setOnCheckedChangeListener((b,checked)->{
            prefs.edit().putBoolean(addressKey("auto_address"),checked).apply();
            manualAddress.setVisibility(checked?View.GONE:View.VISIBLE);
            CameraDiscovery.invalidate();FileTransfers.invalidate();ProgramRepository.invalidate(cameraModel);CaptureService.checked=false;
            CaptureService.cameraHost="";lastProbeKey=null;lastObservedKey=null;
            if(checked)scheduleDiscovery();
        });
        section(p,"Camera settings");
        cameraSounds=action(p,"Camera sounds · Read from camera",0,()->showCameraSounds(),true);
        cameraSoundDetail=label(p,"Controls the camera beeper.",13,Ui.MUTED,false);
        ui.gap(p,10);
        cameraSettings=action(p,"LEDs and photo quality",0,()->showCameraSettings(),true);
        section(p,"Storage");
        format=action(p,"Format SD card",2,()->new AlertDialog.Builder(this)
            .setTitle("Erase every file on the camera?")
            .setMessage("Back up important photos and videos first. Formatting cannot be undone. Keep the camera powered on.")
            .setNegativeButton("Cancel",null).setPositiveButton("Erase and format",(d,w)->launch("FORMAT")).show(),true);
        formatDetail=label(p,"",13,Ui.MUTED,false);

        section(p,"Diagnostics");
        LinearLayout logActions=ui.row();
        ui.half(logActions,ui.button("View log",0,()->showLog()),true);
        ui.half(logActions,ui.button("Share log",0,()->shareLog()),false);ui.full(p,logActions);
        ui.gap(p,14);version=label(p,"Version 0.14.0",12,Ui.MUTED,false);
    }
    private void showLog(){
        ScrollView scroll=new ScrollView(this);logView=ui.text(CaptureService.history(),12,Ui.INK,false);
        logView.setTypeface(Typeface.MONOSPACE);logView.setTextIsSelectable(true);
        int pad=ui.dp(16);logView.setPadding(pad,pad,pad,pad);scroll.addView(logView);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Activity log").setView(scroll)
            .setNegativeButton("Close",(a,b)->logView=null).setPositiveButton("Share",(a,b)->{logView=null;shareLog();}).create();
        d.setOnDismissListener(x->logView=null);d.show();
    }
    private void shareLog(){
        Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,CaptureService.history());
        startActivity(Intent.createChooser(i,"Share camera log"));
    }
    CameraModel cameraModel(){return cameraModel;}
    private String addressKey(String key){return cameraModel==CameraModel.YI?key:"lamax."+key;}
    private int integer(EditText e){return Integer.parseInt(e.getText().toString().trim());}
    private void switchModel(CameraModel next){
        if(busy())return;
        if(wifi.connected()||wifi.connecting())wifi.cancel();
        CaptureService.formatResult="";cameraModel=next;prefs.edit().putString("camera_model",next.name()).apply();
        CaptureService.checked=false;CaptureService.cameraName=next.label;CaptureService.cameraHost="";
        CaptureService.battery="Not checked";CaptureService.card="Not checked";CaptureService.cardFree="";
        FileTransfers.invalidate();ProgramRepository.invalidate(next);
        host.setText(prefs.getString(addressKey("host"),next.host));
        port.setText(prefs.getString(addressKey("port"),Integer.toString(next.port)));
        autoAddress.setChecked(prefs.getBoolean(addressKey("auto_address"),true));
        manualAddress.setVisibility(autoAddress.isChecked()?View.GONE:View.VISIBLE);
        wifiAttempted=false;scheduleDiscovery();
    }
    private void showCameraSounds(){
        CameraSounds.State current=CameraSounds.get(ProgramRepository.get());
        if(cameraModel!=CameraModel.YI){
            new AlertDialog.Builder(this).setTitle("Camera sounds")
                .setMessage("Change camera sounds in the Lamax camera menu.")
                .setPositiveButton("OK",null).show();return;
        }
        if(!CameraSounds.fresh(current,cameraModel,ready(),CaptureService.cameraSource)){
            String message=ready()?"Read the current sound setting from the camera.":"Connect to the camera Wi-Fi, then read its sound setting.";
            if(!current.error.isEmpty())message+="\n\nLast camera operation: "+current.error;
            new AlertDialog.Builder(this).setTitle("Read camera sounds").setMessage(message)
                .setNegativeButton("Cancel",null).setPositiveButton("Read camera",(d,w)->launch("CAMERA_SOUND_READ")).show();return;
        }
        List<String> values=CameraSounds.choices(current.options);
        String actual=current.value;
        if(values.isEmpty()||actual==null||actual.isEmpty()){
            new AlertDialog.Builder(this).setTitle("Camera sounds")
                .setMessage("This camera has not reported a writable sound setting. Read again, or use the camera's own app.")
                .setNegativeButton("Close",null).setPositiveButton("Read again",(d,w)->launch("CAMERA_SOUND_READ")).show();return;
        }
        String[] labels=new String[values.size()];
        for(int i=0;i<values.size();i++)labels[i]=CameraSounds.label(values.get(i));
        final int[] choice={values.indexOf(actual)};
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Camera sounds")
            .setSingleChoiceItems(labels,choice[0],(d,w)->choice[0]=w)
            .setNegativeButton("Cancel",null).setPositiveButton("Apply",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(choice[0]<0){Toast.makeText(this,"Choose a sound level",Toast.LENGTH_SHORT).show();return;}
            String value=values.get(choice[0]);
            CameraSounds.State latest=CameraSounds.get(ProgramRepository.get());
            if(!CameraSounds.fresh(latest,cameraModel,ready(),CaptureService.cameraSource)||
                !current.source.equals(latest.source)||!CameraSounds.choices(latest.options).contains(value)){
                Toast.makeText(this,"Read camera sounds again before changing them.",Toast.LENGTH_LONG).show();dialog.dismiss();return;
            }
            if(value.equals(latest.value)){dialog.dismiss();return;}
            try{
                requestProgram(cameraRequest("CAMERA_SOUND").putExtra("setting_value",value).putExtra("expected_source",current.source));
                dialog.dismiss();
            }catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}
        }));
        dialog.show();
    }
    private void renderCameraSounds(boolean busy){
        CameraSounds.State current=CameraSounds.get(ProgramRepository.get());
        cameraSounds.setEnabled(!busy&&queuedAction==null);
        if(cameraModel!=CameraModel.YI){
            cameraSounds.setText("Camera sounds");
            cameraSoundDetail.setText("Change sounds in the Lamax camera menu.");return;
        }
        if(CameraSounds.accepts(activeAction())){
            boolean writing="CAMERA_SOUND".equals(activeAction());
            cameraSounds.setText(writing?"Camera sounds · Verifying…":"Camera sounds · Reading…");
            cameraSoundDetail.setText(writing?"Applying the sound level and reading it back from the camera.":
                "Reading the camera sound setting.");return;
        }
        boolean fresh=CameraSounds.fresh(current,cameraModel,ready(),CaptureService.cameraSource);
        String value=current.value;
        if(fresh&&value!=null&&!value.isEmpty()){
            cameraSounds.setText("Camera sounds · "+CameraSounds.label(value));
            cameraSoundDetail.setText(CameraSounds.choices(current.options).isEmpty()?
                "Read from the camera. Remote changes are unavailable.":"Read from the camera. Controls the camera beeper.");return;
        }
        cameraSounds.setText(ready()?"Camera sounds · Read from camera":"Camera sounds · Connect camera");
        cameraSoundDetail.setText(!current.error.isEmpty()?"Sound setting unverified. Tap to read again.":
            ready()?"Tap to read the current sound setting.":"Connect to camera Wi-Fi to read its sound setting.");
    }
    private void showCameraSettings(){
        ProgramRepository.State current=ProgramRepository.get();
        if(cameraModel!=CameraModel.YI){
            new AlertDialog.Builder(this).setTitle("Lamax settings").setMessage("Remote setting writes are not verified. Use the camera menu.").setPositiveButton("OK",null).show();return;
        }
        if(!CameraSounds.fresh(current,cameraModel,ready(),CaptureService.cameraSource)||current.options.isEmpty()){
            new AlertDialog.Builder(this).setTitle("Read camera settings").setMessage("Read available settings before making changes.")
                .setNegativeButton("Cancel",null).setPositiveButton("Read",(d,w)->launch("PROGRAM_CHECK")).show();return;
        }
        List<String> keys=new ArrayList<>(),labels=new ArrayList<>();
        String[] names={"LED indicators","Photo quality","Date stamp"};
        String[] codes={"led_mode","photo_quality","photo_stamp"};
        for(int i=0;i<codes.length;i++)if(current.options.containsKey(codes[i])){
            keys.add(codes[i]);labels.add(names[i]+" · "+current.actual.getOrDefault(codes[i],"unknown"));
        }
        if(keys.isEmpty()){Toast.makeText(this,"No supported settings reported",Toast.LENGTH_SHORT).show();return;}
        new AlertDialog.Builder(this).setTitle("Camera settings").setItems(labels.toArray(new String[0]),(d,w)->{
            String key=keys.get(w);List<String> values=current.options.get(key);
            new AlertDialog.Builder(this).setTitle(labels.get(w)).setItems(values.toArray(new String[0]),(dd,v)->{
                try{requestProgram(cameraRequest("CAMERA_SETTING").putExtra("setting_key",key).putExtra("setting_value",values.get(v)).putExtra("expected_source",current.source));}
                catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}
            }).setNegativeButton("Cancel",null).show();
        }).setNegativeButton("Close",null).show();
    }
    private void setupWifi(){
        if(cameraModel!=CameraModel.YI)return;
        if(busy()||wifi.connecting())return;
        if(!WifiAutoConnect.supported())return;
        LinearLayout fields=ui.column();
        fields.setPadding(ui.dp(24),ui.dp(4),ui.dp(24),0);
        label(fields,"Camera hotspot name (SSID)",13,Ui.MUTED,true);
        EditText name=ui.field(wifi.ssid(),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setHint("YDXJ_...");ui.full(fields,name);
        ui.gap(fields,12);
        label(fields,"Wi-Fi password",13,Ui.MUTED,true);
        EditText password=ui.field("",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setHint(wifi.configured()?"Leave blank to keep saved password":"WPA2 password");
        password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        ui.full(fields,password);
        ui.gap(fields,10);
        CheckBox remember=new CheckBox(this);
        remember.setText("Reconnect when the app opens");
        remember.setTextColor(Ui.INK);remember.setMinHeight(ui.dp(48));
        remember.setChecked(!wifi.configured()||wifi.enabled());ui.full(fields,remember);
        label(fields,"Android asks you to approve the camera the first time. The password stays encrypted on this phone.",13,Ui.MUTED,false);
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("Camera Wi-Fi").setView(fields)
            .setNegativeButton("Cancel",null).setPositiveButton("Save and connect",null);
        if(wifi.configured())builder.setNeutralButton("Forget",(d,w)->{
            try{wifi.forget();wifiAttempted=true;scheduleDiscovery();}
            catch(Exception e){Toast.makeText(this,"Could not remove saved Wi-Fi details",Toast.LENGTH_LONG).show();}
        });
        AlertDialog dialog=builder.create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                wifi.configure(name.getText().toString(),password.getText().toString(),remember.isChecked());
                password.setText("");dialog.dismiss();wifiAttempted=false;
                handler.postDelayed(()->beginWifi(true),250);
            }catch(IllegalArgumentException e){password.setError(e.getMessage());}
            catch(Exception e){password.setError("Could not save credentials securely. Try again.");}
        });
    }
    private void beginWifi(boolean explicit){
        if(!resumed||busy()||!wifi.configured()||!WifiAutoConnect.supported())return;
        wifiAttempted=true;
        if(explicit&&!wifi.permitted()){
            wifiPermissionPending=true;
            if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{Manifest.permission.NEARBY_WIFI_DEVICES},WIFI_PERMISSION);
            else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},WIFI_PERMISSION);
            return;
        }
        wifi.connect();
    }
    private void maintainAutoWifi(){
        if(cameraModel!=CameraModel.YI||!WifiAutoConnect.supported()||!resumed||!hasWindowFocus())return;
        if(wifiPermissionPending){
            if(wifi.permitted()){wifiPermissionPending=false;beginWifi(false);}
            return;
        }
        if(wifiAttempted||!wifi.enabled()||wifi.connected()||wifi.connecting()||
           busy()||(filesPanel!=null&&filesPanel.requestPending()))return;
        if((!manual()&&ready())||(manual()&&CaptureService.checked&&!CaptureService.cameraHost.isEmpty()))return;
        beginWifi(false);
    }
    private void updateWifiControls(){
        if(!WifiAutoConnect.supported())return;
        if(cameraModel==CameraModel.LAMAX){
            wifiStatus.setText("Join LAMAX ACTION X6 in Android Wi-Fi settings.");wifiSetup.setVisibility(View.GONE);wifiNow.setVisibility(View.GONE);return;
        }
        wifiSetup.setVisibility(View.VISIBLE);
        wifiSetup.setText(wifi.configured()?"Edit saved hotspot":"Set up auto-connect");
        wifiSetup.setEnabled(!CaptureService.running&&!discoveryPending&&!wifi.connecting());
        wifiNow.setVisibility(wifi.configured()?View.VISIBLE:View.GONE);
        wifiNow.setEnabled(!CaptureService.running&&!discoveryPending);
        wifiNow.setText(wifi.connecting()?"Cancel Wi-Fi connection":wifi.connected()?"Disconnect app Wi-Fi":"Connect now");
        String text=wifi.configured()?wifi.ssid()+"  /  "+(wifi.enabled()?"Reconnect on launch":"Connect manually"):"Not configured";
        String status=wifi.status();
        if(!status.isEmpty())text+="\n"+status;
        wifiStatus.setText(text);
    }
    private boolean manual(){return !autoAddress.isChecked();}
    private boolean ready(){return CaptureService.checked;}
    private String address(){
        String s=host.getText().toString().trim();
        if(!s.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IllegalArgumentException("Enter a valid IPv4 address");
        for(String part:s.split("\\."))if(Integer.parseInt(part)>255)throw new IllegalArgumentException("Invalid camera IP address");
        return s;
    }
    private void saveAddress(String addr,int p){
        if(!addr.equals(prefs.getString(addressKey("host"),cameraModel.host))||!Integer.toString(p).equals(prefs.getString(addressKey("port"),Integer.toString(cameraModel.port)))){
            FileTransfers.invalidate();CameraDiscovery.invalidate();ProgramRepository.invalidate(cameraModel);CaptureService.checked=false;CaptureService.cameraHost="";
        }
        prefs.edit().putString(addressKey("host"),addr).putString(addressKey("port"),""+p).apply();
    }
    Intent cameraRequest(String action){
        boolean automaticAddress=autoAddress.isChecked();
        Intent i=new Intent(this,CaptureService.class).setAction(action)
            .putExtra("camera_model",cameraModel.name()).putExtra("auto_address",automaticAddress);
        if(automaticAddress)return i.putExtra("host",cameraModel.host).putExtra("port",cameraModel.port);
        String addr=address();int p=integer(port);if(p<1||p>65535)throw new IllegalArgumentException("Invalid control port");
        saveAddress(addr,p);return i.putExtra("host",addr).putExtra("port",p);
    }
    private Intent fileRequest(String action){return cameraRequest(action);}
    void requestProgram(Intent request){
        if(!requestAction(request))throw new IllegalStateException("Wait for the current camera operation.");
        programNeedRead=false;
    }
    private void launch(String requested) {
        if(queuedAction!=null||(busy()&&!CameraOperationPolicy.preemptible(activeAction(),activeCancelled())))return;
        try{
            if("SAVE_ADDRESS".equals(requested)){
                if(!autoAddress.isChecked())cameraRequest("PROBE");
                Toast.makeText(this,"Address saved",Toast.LENGTH_SHORT).show();return;
            }
            requestAction(cameraRequest(requested));
        }catch(Exception e){
            new AlertDialog.Builder(this).setTitle("Check camera").setMessage(e.getMessage()).setPositiveButton("OK",null).show();
        }
    }
    private void stopAction(){startService(new Intent(this,CaptureService.class).setAction("STOP"));}
    private boolean startRequest(Intent request){
        if(CaptureService.running||!startingAction.isEmpty())return false;
        startingAction=request.getAction();startingAt=SystemClock.elapsedRealtime();
        startingSerial=CaptureService.operationSerial;startingToken=request.getLongExtra("request_token",0);
        cancelStartingToken=-1;
        try{startForegroundService(request);return true;}
        catch(Exception e){
            startingAction="";CaptureService.lastError=e.getMessage()==null?"Cannot start camera action":e.getMessage();
            if(CaptureService.isFileAction(request.getAction())){
                FileTransfers.begin(request.getAction(),startingToken);FileTransfers.fail(request.getAction(),e);
                FileTransfers.finish(request.getAction(),startingToken);
            }
            return false;
        }
    }
    private boolean requestAction(Intent request){
        if(queuedAction!=null)return false;
        if(!busy())return startRequest(request);
        if(CameraOperationPolicy.mayQueue(activeAction(),request.getAction(),activeCancelled(),false)){
            queuedAction=request;
            if(previewActive())pauseLive();
            else if(CaptureService.running&&!CaptureService.stopping)stopAction();
            return true;
        }
        return false;
    }
    private void homeAction(){
        if(ProgramRepository.get().protectedCamera()){
            if(!busy())launch("PROGRAM_CHECK");return;
        }
        if(cameraModel==CameraModel.LAMAX&&ready()){
            ProgramRepository.State s=ProgramRepository.get();
            if(s.nativeState==null||s.nativeState.running()||!s.nativeState.canShoot||!s.error.isEmpty()){
                choosePage(1);return;
            }
        }
        if(previewActive()&&!CaptureService.stopping&&CaptureService.previewReady){launch("SINGLE");return;}
        if(busy()||queuedAction!=null)return;
        if(ready()){launch("SINGLE");return;}
        previewWanted=true;previewRetryAfter=0;lastProbeAt=-30000;
        launch("PREVIEW");
    }
    private void openExternalVideo(){
        if(!previewActive()||!CaptureService.previewReady||livePanel.url().isEmpty())return;
        try{
            externalPlayback=true;livePanel.external();
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(livePanel.url()),"video/*"));
        }catch(ActivityNotFoundException e){
            externalPlayback=false;livePanel.returned();
            new AlertDialog.Builder(this).setTitle("VLC not installed").setMessage(livePanel.url()).setPositiveButton("OK",null).show();
        }
    }
    private void updateOperations(){
        long now=SystemClock.elapsedRealtime();
        if(!startingAction.isEmpty()&&CaptureService.operationSerial!=startingSerial){
            if(CaptureService.running&&cancelStartingToken==startingToken&&!CaptureService.stopping)stopAction();
            startingAction="";cancelStartingToken=-1;
        }else if(!startingAction.isEmpty()&&now-startingAt>5000){
            String missed=startingAction;long token=startingToken;
            startingAction="";cancelStartingToken=-1;
            if(CaptureService.isFileAction(missed)){
                FileTransfers.begin(missed,token);
                FileTransfers.fail(missed,new java.io.IOException("Camera operation did not start"));
                FileTransfers.finish(missed,token);
            }
        }
        if(discoveryPending&&(CaptureService.running||now-discoveryRequestedAt>4000))discoveryPending=false;
        String mode=CaptureService.running?CaptureService.mode:"";
        if("PREVIEW".equals(previousMode)&&mode.isEmpty()&&!CaptureService.lastError.isEmpty())
            previewRetryAfter=now+12000;
        previousMode=mode;
        if(previewActive()&&!externalPlayback&&(selected!=0||!resumed||queuedAction!=null))pauseLive();
        if(CaptureService.running&&"THUMBNAILS".equals(CaptureService.mode)&&
           (queuedAction!=null||selected!=2)&&!CaptureService.stopping)stopAction();
        if(!busy()&&queuedAction!=null&&resumed){
            Intent next=queuedAction;queuedAction=null;startRequest(next);
        }
        if(selected==1&&programNeedRead&&!busy()&&queuedAction==null&&resumed){
            programNeedRead=false;
            if(ready()||(lastObservedKey!=null&&!lastObservedKey.isEmpty()))launch("PROGRAM_CHECK");
        }
        if(selected==2&&photosNeedLoad&&!busy()&&queuedAction==null&&resumed){
            photosNeedLoad=false;filesPanel.opened();
        }
    }
    private final Runnable refresh=new Runnable(){public void run(){
        if(!initialized)return;
        updateOperations();
        maintainDiscovery();
        maintainAutoWifi();
        boolean busy=busy(),formatting="FORMAT".equals(CaptureService.mode),live=previewActive();
        boolean detecting=discoveryPending||"PROBE".equals(CaptureService.mode)||"PREVIEW".equals(startingAction)||(live&&!CaptureService.previewReady);
        boolean actionBusy=busy&&!live;
        boolean actualReady=ready();
        for(View v:locked)v.setEnabled(!busy);
        boolean protectedCamera=ProgramRepository.get().protectedCamera();
        format.setEnabled(!busy&&!protectedCamera&&cameraModel==CameraModel.YI);
        String formatMessage=cameraModel!=CameraModel.YI?"Formatting is not supported remotely on X6.":
            protectedCamera?"Startup program present. Format blocked to protect it. Use Photos → Delete all media instead, while idle.":CaptureService.formatResult;
        formatDetail.setText(formatMessage);
        formatDetail.setTextColor(formatMessage.startsWith("Format failed")?Ui.ERROR:Ui.MUTED);
        cameraSettings.setEnabled(!busy&&!protectedCamera&&cameraModel==CameraModel.YI);
        renderCameraSounds(busy);
        probe.setText("Check connection");updateWifiControls();
        boolean capturing=CaptureService.running&&"SINGLE".equals(CaptureService.mode);
        headerStatus.setText(actualReady?cameraModel.label+"  •  Connected":detecting?"Connecting to camera…":discoveryStatus());
        homeStats.setText("Battery "+("Not checked".equals(CaptureService.battery)?"—":CaptureService.battery.replace(" (battery)",""))+
            "    ·    SD "+(CaptureService.cardFree.isEmpty()?"—":CaptureService.cardFree+" free"));
        if(selected==0){
            if(live&&CaptureService.previewReady&&!CaptureService.stopping){
                livePanel.update(CaptureService.previewGeneration,CaptureService.previewNetwork,CaptureService.cameraHost,cameraModel);
                liveStatus.setText(livePanel.rendering()?"Live view":livePanel.failed()?"Video unavailable":"Opening live view…");
            }else{
                String detail=protectedCamera?"Startup file present. Open Schedule to read program status.":capturing?"Capture in progress":formatting?"Formatting SD card":detecting?"Connecting to camera…":
                    actionBusy?"Camera busy":CaptureService.lastError.isEmpty()?"Connect to "+cameraModel.label:CaptureService.lastError;
                livePanel.showIdle(detail);
                liveStatus.setText(capturing?"Live view paused during capture":actualReady?"Camera connected":"Connect to the camera Wi-Fi");
            }
        }
        boolean canShoot=live&&CaptureService.previewReady&&!CaptureService.stopping&&queuedAction==null;
        ProgramRepository.State observed=ProgramRepository.get();
        boolean lamaxControl=cameraModel==CameraModel.LAMAX&&actualReady&&
            (observed.nativeState==null||observed.nativeState.running()||!observed.nativeState.canShoot||!observed.error.isEmpty());
        single.setText(protectedCamera?"Read camera program":lamaxControl?"Time-lapse controls":
            capturing?"Taking photo…":canShoot||actualReady?"Take photo":detecting?"Connecting…":"Connect camera");
        single.setEnabled(canShoot||(!busy&&queuedAction==null));
        boolean videoControls=live&&CaptureService.previewReady&&!CaptureService.stopping;
        videoActions.setVisibility(!protectedCamera&&selected==0&&(videoControls||(!busy&&actualReady))?View.VISIBLE:View.GONE);
        preview.setText(videoControls?"Retry video":"Retry live view");
        preview.setEnabled(videoControls?(livePanel.failed()||livePanel.rendering()):!busy);
        externalVideo.setVisibility(videoControls?View.VISIBLE:View.GONE);
        externalVideo.setEnabled(videoControls);
        homeResult.setText(capturing||CaptureService.photosDone>0?CaptureService.lastResult:"");
        homeResult.setVisibility(homeResult.getText().length()>0?View.VISIBLE:View.GONE);
        if(programPanel!=null&&selected==1){
            ProgramRepository.State readback=ProgramRepository.get();
            boolean sameCamera=actualReady&&readback.source.equals(CaptureService.cameraSource);
            programPanel.render(cameraModel,busy||queuedAction!=null,sameCamera,
                queuedAction!=null?queuedAction.getAction():activeAction());
        }
        cameraStatus.setText(actualReady?CaptureService.cameraName+"  ("+CaptureService.cameraHost+")":detecting?"Connecting…":"Not connected");
        batteryStatus.setText("Battery: "+CaptureService.battery);
        sdStatus.setText("SD card: "+CaptureService.card);
        sdDetail.setText(CaptureService.cardFree.isEmpty()?"":CaptureService.cardFree+" free");
        sdDetail.setVisibility(CaptureService.cardFree.isEmpty()?View.GONE:View.VISIBLE);
        if(logView!=null&&!CaptureService.history().contentEquals(logView.getText()))logView.setText(CaptureService.history());
        if(filesPanel!=null)filesPanel.refresh(selected==2);
        handler.postDelayed(this,350);
    }};
    private String discoveryStatus(){
        if(wifi.connecting()||wifiPermissionPending)return "Connecting to camera Wi-Fi...";
        if(wifi.enabled()&&wifiAttempted&&!wifi.status().isEmpty()&&!wifi.connected())return wifi.status();
        return lastObservedKey==null||lastObservedKey.isEmpty()?"Join "+cameraModel.label+" Wi-Fi":"Not connected · Tap Check camera";
    }
    private void scheduleDiscovery(){lastObservationAt=-30000;lastProbeAt=-30000;lastProbeKey=null;}
    private void maintainDiscovery(){
        if(!resumed)return;
        long now=SystemClock.elapsedRealtime();
        if(now-lastObservationAt>=1200&&!CaptureService.running){
            lastObservationAt=now;String key=CameraDiscovery.key(this);
            if(!key.equals(lastObservedKey)){
                lastObservedKey=key;lastProbeKey=null;lastProbeAt=-30000;previewRetryAfter=0;
                if(!key.equals(CaptureService.wifiKey)){
                    CaptureService.checked=false;CaptureService.cameraHost="";
                    CaptureService.battery="Not checked";CaptureService.card="Not checked";CaptureService.cardFree="";
                    FileTransfers.invalidate();
                    if(!key.isEmpty())ProgramRepository.invalidate(cameraModel);
                }
            }
        }
        if(busy()||queuedAction!=null||wifi.connecting()||wifiPermissionPending||
           (filesPanel!=null&&filesPanel.requestPending())||!hasWindowFocus()||
           lastObservedKey==null||lastObservedKey.isEmpty())return;
        if(ProgramRepository.get().protectedCamera())return;
        if(selected==0&&previewWanted&&now>=previewRetryAfter){
            if(!ready()&&now-lastProbeAt<10000)return;
            lastProbeAt=now;previewRetryAfter=now+10000;
            automaticRequest("PREVIEW");return;
        }
    }
    private void automaticRequest(String action){
        try{startRequest(cameraRequest(action).putExtra("automatic_probe",true));}
        catch(IllegalArgumentException e){CaptureService.lastError=e.getMessage();}
    }
    @Override protected void onStart(){
        super.onStart();
        if(backgroundAt>0&&(SystemClock.elapsedRealtime()-backgroundAt>35000||
            "Camera Wi-Fi released".equals(wifi.status())))wifiAttempted=false;
    }
    @Override protected void onStop(){backgroundAt=SystemClock.elapsedRealtime();super.onStop();}
    @Override protected void onResume(){
        super.onResume();resumed=true;if(externalPlayback){externalPlayback=false;livePanel.returned();}scheduleDiscovery();handler.post(refresh);
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
        super.onRequestPermissionsResult(r,p,g);
        if(r==12)scheduleDiscovery();
        if(r==WIFI_PERMISSION){
            if(!wifi.permitted()){wifiPermissionPending=false;wifi.connect();}
            else wifiPermissionPending=true;
        }
    }
    @Override protected void onPause(){
        resumed=false;handler.removeCallbacksAndMessages(null);
        if(!externalPlayback)pauseLive();
        if(filesPanel!=null)filesPanel.closed();
        super.onPause();
    }
    @Override protected void onDestroy(){if(livePanel!=null)livePanel.release();super.onDestroy();}
    @Override public void onBackPressed(){if(selected!=0)choosePage(0);else super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("page",selected);}
}
