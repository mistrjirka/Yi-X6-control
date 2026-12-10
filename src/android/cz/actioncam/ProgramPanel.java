package cz.actioncam;

import android.app.*;
import android.content.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** One directly editable schedule, with an independent read-only camera
 * snapshot and a fixed action footer. Valid drafts are saved on the phone
 * automatically, never implicitly installed. */
final class ProgramPanel extends LinearLayout {
    private final MainActivity activity;
    private final Ui ui;
    private final ProgramDraftStore drafts;
    private final PhotoSampleStore samples;
    private final TextView installed,actualProgram,actualStatus,lastRead,draftLabel,preview,storage,storageDetail,sampleLabel,sampleError,help;
    private final LinearLayout editorHost;
    private final Button read,details,primary,test,manualGuide;
    private final EditText assumedMb;
    private final ProgressBar progress;
    private ProgramEditor editor;
    private CameraModel model;
    private ProgramRepository.State state;
    private ProgramOverview overview;
    private ProgramDraftStore.Draft draft;
    private boolean busy,connected,loading,rendered;
    private String activeOperation="";
    private PhotoSampleStore.Result previousAttempt;

    ProgramPanel(MainActivity activity,Ui ui){
        super(activity);this.activity=activity;this.ui=ui;drafts=new ProgramDraftStore(activity);samples=new PhotoSampleStore(activity);
        setOrientation(VERTICAL);setBackgroundColor(Ui.BG);
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(false);scroll.setClipToPadding(false);
        LinearLayout center=ui.column();center.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        center.setPadding(ui.dp(16),ui.dp(4),ui.dp(16),ui.dp(20));
        LinearLayout body=ui.column();body.setFocusableInTouchMode(true);
        center.addView(body,new LayoutParams(Math.min(ui.dp(560),Math.max(ui.dp(200),getResources().getDisplayMetrics().widthPixels-ui.dp(32))),-2));
        center.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int available=r-l-center.getPaddingLeft()-center.getPaddingRight();
            if(available>0&&body.getLayoutParams().width!=Math.min(ui.dp(560),available)){
                body.getLayoutParams().width=Math.min(ui.dp(560),available);body.requestLayout();
            }
        });
        scroll.addView(center,new ScrollView.LayoutParams(-1,-2));
        addView(scroll,new LayoutParams(-1,0,1f));
        draftLabel=label(body,"Saved on phone, not applied",13,Ui.MUTED,false);
        ui.gap(body,8);
        editorHost=ui.column();ui.full(body,editorHost);
        ui.gap(body,18);
        LinearLayout actual=ui.panel(body);
        label(actual,"On camera",14,Ui.MUTED,true);
        installed=label(actual,"Not checked",20,Ui.INK,true);
        actualProgram=label(actual,"",15,Ui.INK,false);
        actualStatus=label(actual,"",13,Ui.MUTED,false);
        lastRead=label(actual,"",12,Ui.MUTED,false);
        LinearLayout buttons=ui.row();
        read=ui.button("Check camera",0,this::read);ui.half(buttons,read,true);
        details=ui.button("Details",0,this::showDetails);ui.half(buttons,details,false);
        ui.gap(actual,6);ui.full(actual,buttons);
        ui.gap(body,16);

        storage=label(body,"",17,Ui.INK,true);
        LinearLayout storageFields=ui.column();storageFields.setVisibility(GONE);
        Button storageToggle=ui.button("Storage estimate details",0,()->{
            boolean open=storageFields.getVisibility()!=VISIBLE;
            storageFields.setVisibility(open?VISIBLE:GONE);
        });
        ui.full(body,storageToggle);ui.full(body,storageFields);
        sampleLabel=label(storageFields,"No measured photo",15,Ui.INK,true);
        ui.gap(storageFields,4);
        test=ui.button("Test photo size",0,this::testPhoto);ui.full(storageFields,test);
        sampleError=label(storageFields,"",13,Ui.MUTED,false);
        ui.gap(storageFields,6);
        label(storageFields,"Assumed MB/photo (if not measured)",13,Ui.MUTED,true);
        assumedMb=ui.field("2.8",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        assumedMb.setContentDescription("Assumed megabytes per photo");ui.full(storageFields,assumedMb);
        ui.gap(storageFields,6);
        storageDetail=label(storageFields,"",13,Ui.MUTED,false);
        ui.gap(body,12);
        manualGuide=ui.button("Manual camera setup",0,this::showLamaxSetup);ui.full(body,manualGuide);

        LinearLayout footer=ui.column();footer.setPadding(ui.dp(16),ui.dp(6),ui.dp(16),ui.dp(8));
        footer.setBackgroundColor(Ui.SURFACE);ui.line(this);ui.full(this,footer);
        preview=label(footer,"",14,Ui.INK,true);
        help=label(footer,"",12,Ui.MUTED,false);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);progress.setVisibility(GONE);ui.full(footer,progress);
        ui.gap(footer,4);
        primary=ui.button("Check camera",1,this::primary);ui.full(footer,primary);
        assumedMb.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int b,int c){
                if(!loading){saveDraft();update();}
            }
            public void afterTextChanged(Editable e){}
        });
        state=ProgramRepository.get();setModel(activity.cameraModel());
        update();
    }
    private TextView label(LinearLayout p,String text,int sp,int color,boolean bold){
        TextView t=ui.text(text,sp,color,bold);ui.full(p,t);return t;
    }
    private void row(LinearLayout parent,String name,String value){
        LinearLayout r=ui.row();r.setGravity(Gravity.TOP);r.setPadding(0,ui.dp(3),0,ui.dp(3));
        TextView key=ui.text(name,14,Ui.MUTED,false);
        TextView val=ui.text(value,14,Ui.INK,true);val.setGravity(Gravity.END|Gravity.TOP);
        LayoutParams left=new LayoutParams(0,-2,0.44f);left.rightMargin=ui.dp(8);
        r.addView(key,left);r.addView(val,new LayoutParams(0,-2,0.56f));ui.full(parent,r);
    }
    private void setModel(CameraModel next){
        loading=true;model=next;draft=drafts.load(next);editorHost.removeAllViews();
        editor=new ProgramEditor(activity,ui,draft.program,drafts.workingHours(next),state,p->{
            if(loading)return;
            saveDraft();update();
        });
        ui.full(editorHost,editor);
        assumedMb.setText(java.math.BigDecimal.valueOf(draft.mb).stripTrailingZeros().toPlainString());
        manualGuide.setVisibility(model==CameraModel.LAMAX?VISIBLE:GONE);
        loading=false;rendered=false;
    }
    private double manualMb(){
        try{
            double d=Double.parseDouble(assumedMb.getText().toString().trim());
            return Double.isFinite(d)&&d>0&&d<=1000?d:Double.NaN;
        }catch(RuntimeException e){return Double.NaN;}
    }
    private void saveDraft(){
        AutonomousProgram p=editor.value();double mb=manualMb();
        drafts.rememberHours(model,editor.workingHours());
        // A storage estimate must not block saving capture settings.
        if(!Double.isFinite(mb))mb=draft.mb;
        if(p!=null){
            String signature=p.id()+":"+mb;
            if(!draft.saved||!signature.equals(draft.program.id()+":"+draft.mb))draft=drafts.save(p,mb);
        }
    }
    void render(CameraModel next,boolean busy,boolean connected,String action){
        ProgramRepository.State snapshot=ProgramRepository.get();
        if(snapshot.model!=next)return;
        boolean change=state!=snapshot;
        state=snapshot;
        if(next!=model){setModel(next);change=true;}
        PhotoSampleStore.Result attempt=PhotoSampleStore.lastAttempt();
        if(rendered&&!change&&this.busy==busy&&this.connected==connected&&activeOperation.equals(action)&&previousAttempt==attempt)return;
        this.busy=busy;this.connected=connected;this.activeOperation=action;previousAttempt=attempt;
        if(change){loading=true;editor.cameraChanged(state);loading=false;saveDraft();}
        update();
    }
    private static String captureDescription(AutonomousProgram p){
        if(p==null)return "";
        String cadence=ProgramOverview.cadence(p);
        if(p.mode==AutonomousProgram.Mode.WINDOW)cadence+=" · "+ProgramOverview.spacing(p)+" apart";
        if(p.mode==AutonomousProgram.Mode.BURST)cadence+=" · "+p.burst;
        return cadence;
    }
    private String scheduleEvidence(){
        String value=state.actual.getOrDefault("daily_status","");
        if(value.startsWith("fallback:"))return "Last script report: clock invalid, all-day fallback";
        if("outside-window".equals(value))return "Last script report: outside capture hours";
        if("scheduled-capture".equals(value))return "Last script report: inside capture hours";
        return "";
    }
    private void update(){
        if(loading||editor==null||state.model!=model)return;
        rendered=true;
        AutonomousProgram p=editor.value();
        overview=ProgramOverview.from(model,state,p,connected);
        installed.setText(overview.installed);
        installed.setTextColor(overview.installedVerified?Ui.SUCCESS:Ui.INK);
        AutonomousProgram actual=state.program;
        actualProgram.setVisibility(actual==null?GONE:VISIBLE);
        if(actual!=null)actualProgram.setText(actual.schedule.label()+"\n"+captureDescription(actual)+" · "+ProgramOverview.resolution(actual));
        String script=scheduleEvidence();
        actualStatus.setText(overview.activity+(script.isEmpty()?"":"\n"+script));
        lastRead.setText(state.readAt==0?"Not checked":new java.text.SimpleDateFormat("'Checked' HH:mm",Locale.ROOT).format(new Date(state.readAt))+
            (overview.fresh?"":" · last known state"));
        read.setEnabled(!busy);editor.editable(!busy);assumedMb.setEnabled(!busy);manualGuide.setEnabled(!busy&&p!=null);
        draftLabel.setText(p==null?"Fix the highlighted settings":overview.matching&&overview.fresh?"Matches camera settings":"Saved on phone · apply to camera below");
        boolean measuring="PHOTO_SIZE_TEST".equals(activeOperation);
        String status=measuring?"Taking and measuring one photo…":"PROGRAM_INSTALL".equals(activeOperation)?"Writing and verifying program…":
            "LAMAX_START".equals(activeOperation)?"Starting camera capture…":"LAMAX_STOP".equals(activeOperation)?"Stopping camera capture…":
            busy?"Checking / communicating with camera…":"";
        progress.setVisibility(busy?VISIBLE:GONE);
        preview.setText(p==null?"Program settings incomplete":p.schedule.label()+"\n"+captureDescription(p)+" · "+
            (resolution(p).isEmpty()?"Current resolution":resolution(p)));
        String next=overview.next;
        if(p!=null&&overview.action==ProgramOverview.Action.INSTALL)next=p.schedule.scheduled()?"Apply scheduled capture":"Apply continuous capture";
        if(overview.action==ProgramOverview.Action.EDIT)next="Check settings above";
        primary.setText(busy?"Please wait…":next);
        boolean allowed=overview.action!=ProgramOverview.Action.EDIT&&(p!=null||
            overview.action==ProgramOverview.Action.READ||overview.action==ProgramOverview.Action.LAMAX_STOP);
        primary.setEnabled(!busy&&allowed);
        String reason=overview.reason;
        if(p==null&&overview.action!=ProgramOverview.Action.READ&&overview.action!=ProgramOverview.Action.LAMAX_STOP)
            reason="Fix the highlighted settings before applying.";
        help.setText(busy?status:!state.error.isEmpty()?"Last camera operation failed. See Details.":reason);
        help.setTextColor(!state.error.isEmpty()||overview.action==ProgramOverview.Action.EDIT?Ui.ERROR:Ui.MUTED);
        updateStorage(p,measuring);
    }
    private String resolution(AutonomousProgram p){
        return p==null?"":p.resolution.isEmpty()?state.actual.getOrDefault("photo_size",""):p.resolution;
    }
    private void updateStorage(AutonomousProgram p,boolean measuring){
        PhotoSampleStore.Result sample=samples.load(model);
        String quality=state.actual.getOrDefault("photo_quality","");
        // Network handles can change after reconnection. A previous real JPEG
        // is still useful as an estimate at the same resolution, but not proof
        // of the current camera's settings. Never use a known quality mismatch.
        boolean matching=sample!=null&&p!=null&&sample.sample.resolution.equals(resolution(p))&&
            (quality.isEmpty()||sample.sample.quality.equals(quality));
        boolean currentSample=matching&&overview.fresh&&sample.source.equals(state.source)&&sample.sample.matches(resolution(p),quality);
        double mb=matching?sample.sample.megabytes():manualMb();
        sampleLabel.setText(matching?String.format(Locale.ROOT,"%.2f MB/photo · %s",mb,currentSample?"measured (1 JPEG)":"previous JPEG test"):
            sample!=null?String.format(Locale.ROOT,"Last test: %.2f MB · %s (not used)",sample.sample.megabytes(),sample.sample.resolution):"No measured JPEG yet");
        if(matching)sampleLabel.setText(sampleLabel.getText()+"\n"+sample.sample.resolution+" · "+
            new java.text.SimpleDateFormat("dd MMM HH:mm",Locale.ROOT).format(new Date(sample.sample.timestamp)));
        assumedMb.setEnabled(!busy&&!matching);
        boolean idle=false;
        if(model==CameraModel.YI){
            try{CameraMaintenance.requireIdle(state.actual);idle=state.installed==ProgramRepository.Installed.ABSENT;}
            catch(Exception ignored){}
        }else idle=state.nativeState!=null&&state.nativeState.canShoot;
        boolean sizeAllowed=p!=null&&!resolution(p).isEmpty()&&
            (p.resolution.isEmpty()||resolution(p).equals(state.actual.getOrDefault("photo_size",""))||
             state.options.getOrDefault("photo_size",Collections.emptyList()).contains(resolution(p)));
        test.setText(measuring?"Measuring JPEG…":"Test photo size");
        test.setEnabled(!busy&&overview.fresh&&idle&&sizeAllowed);
        PhotoSampleStore.Result attempt=PhotoSampleStore.lastAttempt();
        String message=measuring?"One new JPEG will be left on the SD card.":
            !overview.fresh?"Check camera to enable a real photo test.":
            !idle?model==CameraModel.YI?"Power off and remove any startup program; camera must be idle.":"Stop capture and check camera before testing.":
            !sizeAllowed?"Select an available resolution.":"Takes one photo and restores settings. The test JPEG stays on SD.";
        if(attempt!=null&&attempt.model==model&&!attempt.error.isEmpty()&&!measuring){
            message="Last test failed: "+attempt.error;
        }
        sampleError.setText(message);
        sampleError.setTextColor(attempt!=null&&attempt.model==model&&!attempt.error.isEmpty()&&!measuring?Ui.ERROR:Ui.MUTED);
        if(p==null||!Double.isFinite(mb)){
            storage.setText("Estimate unavailable");storageDetail.setText("Enter valid program settings and photo size.");return;
        }
        double daily=p.photosPerDay()*mb/1000;
        double days=p.days(state.freeBytes,mb);
        storage.setText(Double.isFinite(days)?String.format(Locale.ROOT,"~%.1f days until full",days):"Free capacity not checked");
        String detail=String.format(Locale.ROOT,"~%,.0f photos/day · %.2f GB/day\nAt %.2f MB/photo (%s)",p.photosPerDay(),daily,mb,matching?(currentSample?"measured":"previous test"):"assumed");
        if(p.schedule.scheduled()){
            double fallback=p.count*86400.0/p.periodSeconds*mb/1000;
            detail+=String.format(Locale.ROOT,"\nClock fallback: %.2f GB/day",fallback);
            if(state.freeBytes>=0)detail+=String.format(Locale.ROOT," (~%.1f days)",state.freeBytes/(fallback*1e9));
        }
        storageDetail.setText(detail+"\nJPEG size varies with the scene. Battery life excluded.");
    }
    private void read(){
        try{activity.requestProgram(activity.cameraRequest("PROGRAM_CHECK"));}
        catch(Exception e){alert("Cannot check camera",e.getMessage());}
    }
    private void testPhoto(){
        AutonomousProgram p=editor.value();
        if(p==null||!test.isEnabled())return;
        final String size=resolution(p),source=state.source;
        new AlertDialog.Builder(activity).setTitle("Measure actual JPEG size?")
            .setMessage("Take one photo at "+size+". The JPEG stays on the SD card. Previous camera settings are restored.")
            .setNegativeButton("Cancel",null).setPositiveButton("Take test photo",(d,w)->{
                try{activity.requestProgram(activity.cameraRequest("PHOTO_SIZE_TEST").putExtra("resolution",size).putExtra("expected_source",source));}
                catch(Exception e){alert("Cannot test photo size",e.getMessage());}
            }).show();
    }
    private void primary(){
        if(busy||overview==null)return;
        switch(overview.action){
            case INSTALL:confirmInstall();break;
            case START_GUIDE:showYiStart();break;
            case CHANGE_GUIDE:showChange();break;
            case MANUAL_GUIDE:showLamaxSetup();break;
            case LAMAX_START:confirmLamax(true);break;
            case LAMAX_STOP:confirmLamax(false);break;
            case READ:read();break;
            default:break;
        }
    }
    private void confirmLamax(boolean start){
        final String source=state.source;
        final AutonomousProgram p=editor.value();
        if(source.isEmpty()||(start&&p==null))return;
        new AlertDialog.Builder(activity).setTitle(start?"Start camera time-lapse?":"Stop camera time-lapse?")
            .setMessage(start?ProgramOverview.cadence(p)+" · "+ProgramOverview.resolution(p)+
                "\nUnlimited duration. The camera performs capture. Verify photos after disconnecting.":
                "Stops native photo time-lapse on the camera.")
            .setNegativeButton("Cancel",null).setPositiveButton(start?"Start":"Stop",(d,w)->{
                try{
                    activity.requestProgram(activity.cameraRequest(start?"LAMAX_START":"LAMAX_STOP")
                        .putExtra("expected_source",source).putExtra("program_period",(p==null?20:p.periodSeconds))
                        .putExtra("resolution",p==null?"":p.resolution));
                }catch(Exception e){alert("Camera command failed",e.getMessage());}
            }).show();
    }
    private void confirmInstall(){
        final AutonomousProgram p=overview.resolved;
        final String source=state.source;
        if(p==null||source.isEmpty())return;
        LinearLayout box=dialogBody();
        label(box,ProgramOverview.cadence(p),20,Ui.INK,true);
        row(box,"When",p.schedule.label());
        if(p.mode!=AutonomousProgram.Mode.CONTINUOUS)row(box,"Photo spacing",ProgramOverview.spacing(p));
        row(box,"Resolution",ProgramOverview.resolution(p));
        row(box,"Starts","Next power-on");
        ui.gap(box,10);
        label(box,"The app writes the startup program to SD and verifies it.",14,Ui.MUTED,false);
        if(p.schedule.scheduled()){
            row(box,"Outside windows","No new groups");
            row(box,"Invalid clock","Capture all day");
            label(box,"Experimental daily scheduling. Groups may finish after a window ends. Clock sync uses phone local time; no automatic daylight-saving adjustment.",14,Ui.MUTED,false);
        }
        ui.gap(box,8);label(box,"Test without the phone before leaving it unattended.",14,Ui.INK,true);
        if(p.mode==AutonomousProgram.Mode.WINDOW)label(box,"Exact frame count is not yet verified.",13,Ui.MUTED,false);
        new AlertDialog.Builder(activity).setTitle("Install on camera?").setView(wrap(box))
            .setNegativeButton("Cancel",null).setPositiveButton("Install",(d,w)->{
                try{
                    activity.requestProgram(activity.cameraRequest("PROGRAM_INSTALL").putExtra("program_mode",p.mode.name())
                        .putExtra("program_count",p.count).putExtra("program_gap",p.gapMs)
                        .putExtra("program_period",p.periodSeconds).putExtra("resolution",p.resolution)
                        .putExtra("program_burst",p.burst).putExtra("daily_windows",p.schedule.encode()).putExtra("expected_source",source));
                }catch(Exception e){alert("Installation failed",e.getMessage());}
            }).show();
    }
    private LinearLayout dialogBody(){
        LinearLayout box=ui.column();box.setPadding(ui.dp(24),ui.dp(8),ui.dp(24),ui.dp(16));return box;
    }
    private ScrollView wrap(LinearLayout box){ScrollView scroll=new ScrollView(activity);scroll.addView(box);return scroll;}
    private void step(LinearLayout box,int number,String title,String description){
        LinearLayout r=ui.row();r.setGravity(Gravity.TOP);
        TextView n=ui.text(Integer.toString(number),15,Ui.ACCENT,true);n.setGravity(Gravity.CENTER);
        n.setBackground(ui.shape(Ui.FIELD,18));
        r.addView(n,new LinearLayout.LayoutParams(ui.dp(32),ui.dp(32)));
        LinearLayout body=ui.column();LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.leftMargin=ui.dp(12);r.addView(body,lp);
        label(body,title,16,Ui.INK,true);label(body,description,14,Ui.MUTED,false);
        ui.full(box,r);ui.gap(box,14);
    }
    private void showYiStart(){
        LinearLayout box=dialogBody();
        step(box,1,"Power-cycle the camera","Turn it off, then on. The SD startup program should begin after 10 s.");
        step(box,2,"Disconnect the phone","Leave the camera powered. Check that new JPEGs appear.");
        step(box,3,"Verify capture","Use Check camera twice, at least one group apart, or inspect the SD card.");
        ui.line(box);ui.gap(box,10);
        label(box,"Stop or change program",16,Ui.INK,true);
        label(box,"Power off. Remove or rename autoexec.ash on the SD card before starting again.",14,Ui.MUTED,false);
        new AlertDialog.Builder(activity).setTitle("Run the installed program").setView(wrap(box)).setPositiveButton("Close",null).show();
    }
    private void showChange(){
        LinearLayout box=dialogBody();
        step(box,1,"Power off","Do not change settings while the startup script may be running.");
        step(box,2,"Remove the old startup file","Use an SD-card reader. Back up autoexec.ash, then rename or remove it.");
        step(box,3,"Read camera again","Reinsert the card, power on, then use Check camera and Install program.");
        new AlertDialog.Builder(activity).setTitle("Change installed program").setView(wrap(box)).setPositiveButton("Close",null).show();
    }
    private void showLamaxSetup(){
        AutonomousProgram p=editor.value();
        if(p==null)return;
        LinearLayout box=dialogBody();
        step(box,1,"Open camera settings","Set Time-lapse to ON. Set Photo interval to "+p.periodSeconds+" s.");
        step(box,2,"Set photo resolution",p.resolution.isEmpty()?"Keep the current photo resolution.":p.resolution);
        step(box,3,"Start time-lapse","Select Self-timer (time-lapse) mode. Press the shutter button.");
        step(box,4,"Disconnect and verify","Keep the camera powered and check for new photos. Press shutter again to stop.");
        ui.line(box);ui.gap(box,8);label(box,"Use the camera shutter if remote start is unavailable. Power-on startup is unsupported.",13,Ui.MUTED,false);
        new AlertDialog.Builder(activity).setTitle("Set up Lamax X6").setView(wrap(box)).setPositiveButton("Close",null).show();
    }
    private void showDetails(){
        LinearLayout box=dialogBody();
        row(box,"Camera",model.label);
        row(box,model==CameraModel.LAMAX?"Native mode":"Startup file",overview==null?"Not checked":overview.installed);
        if(state==null){label(box,"Check camera first.",14,Ui.MUTED,false);
            new AlertDialog.Builder(activity).setTitle("Camera details").setView(wrap(box)).setPositiveButton("Close",null).show();return;}
        if(state.program!=null&&model==CameraModel.YI)row(box,"Program ID",state.program.id());
        if(model==CameraModel.LAMAX){
            row(box,"Firmware",state.actual.getOrDefault("firmware","Not reported"));
            row(box,"Capture duration",state.actual.getOrDefault("duration","Not reported"));
        }
        if(state.readAt>0)row(box,"Last check",new java.text.SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date(state.readAt)));
        if(state.photoCount>=0)row(box,"JPEGs on SD",Long.toString(state.photoCount));
        if(!state.checkpoint.isEmpty())row(box,"Script checkpoint",state.checkpoint);
        if(state.actual.containsKey("camera_clock"))row(box,"Camera clock",state.actual.get("camera_clock"));
        if(state.actual.containsKey("daily_status"))row(box,"Schedule last reported",state.actual.get("daily_status"));
        if(state.freeBytes>=0)row(box,"Reported free",String.format(Locale.ROOT,"%.2f GB",state.freeBytes/1e9));
        ui.gap(box,8);label(box,state.execution,14,Ui.MUTED,false);
        if(!state.error.isEmpty()){ui.gap(box,8);label(box,state.error,14,Ui.ERROR,false);}
        ui.gap(box,8);label(box,"Storage estimate assumes the selected photo size. Actual JPEG sizes vary; battery life is not included.",13,Ui.MUTED,false);
        new AlertDialog.Builder(activity).setTitle("Camera details").setView(wrap(box)).setPositiveButton("Close",null).show();
    }
    private void alert(String title,String message){
        new AlertDialog.Builder(activity).setTitle(title).setMessage(message==null?"Operation failed":message)
            .setPositiveButton("OK",null).show();
    }
}
