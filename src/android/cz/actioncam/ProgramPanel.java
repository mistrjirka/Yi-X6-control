package cz.actioncam;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Readable overview. Camera readback and phone draft each have a separate
 * summary, and only explicit actions install a camera-resident program. */
final class ProgramPanel extends LinearLayout {
    private final MainActivity activity;
    private final Ui ui;
    private final ProgramDraftStore drafts;
    private final TextView installed,actualCadence,boot,capture,lastRead,operation,actualKind,draftLabel,
        draftCadence,draftKind,storage,storageDetail,help;
    private final LinearLayout actualFields,draftFields;
    private final TextView desiredHeading;
    private final ValueRow actualSpacing,actualResolution,draftSpacing,draftResolution;
    private final Button read,details,edit,primary,manualGuide;
    private final ProgressBar progress;
    private CameraModel model;
    private ProgramDraftStore.Draft draft;
    private ProgramRepository.State state;
    private ProgramOverview overview;
    private boolean busy,connected,rendered;
    private String activeOperation="";
    private static final class ValueRow {
        final LinearLayout container;
        final TextView value;
        ValueRow(LinearLayout container,TextView value){this.container=container;this.value=value;}
        void set(String text){value.setText(text);}
        void visible(boolean visible){container.setVisibility(visible?VISIBLE:GONE);}
    }

    ProgramPanel(MainActivity activity,Ui ui){
        super(activity);this.activity=activity;this.ui=ui;drafts=new ProgramDraftStore(activity);
        setOrientation(VERTICAL);
        LinearLayout actual=ui.panel(this);
        label(actual,"On camera",17,Ui.MUTED,true);
        ui.gap(actual,3);
        installed=label(actual,"Not checked",22,Ui.INK,true);
        actualCadence=label(actual,"",22,Ui.INK,true);
        actualKind=label(actual,"",13,Ui.MUTED,false);
        actualFields=ui.column();ui.full(actual,actualFields);
        actualSpacing=row(actualFields,"Photo spacing","");
        actualResolution=row(actualFields,"Resolution","");
        ui.gap(actual,8);
        boot=row(actual,"Start method","").value;
        capture=row(actual,"Capture activity","").value;
        ui.gap(actual,5);
        lastRead=label(actual,"Not read yet",12,Ui.MUTED,false);
        operation=label(actual,"",13,Ui.MUTED,false);operation.setVisibility(GONE);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);progress.setVisibility(GONE);ui.full(actual,progress);
        ui.gap(actual,8);
        LinearLayout cameraActions=ui.row();
        read=ui.button("Check camera",0,this::read);ui.half(cameraActions,read,true);
        details=ui.button("Details",0,this::showDetails);ui.half(cameraActions,details,false);
        ui.full(actual,cameraActions);
        ui.gap(this,16);
        LinearLayout desired=ui.column();ui.full(this,desired);
        desiredHeading=label(desired,"Program to use",19,Ui.INK,true);
        draftLabel=label(desired,"Phone draft",13,Ui.MUTED,false);
        draftFields=ui.column();ui.full(desired,draftFields);
        ui.gap(draftFields,8);
        draftCadence=label(draftFields,"",24,Ui.INK,true);
        draftKind=label(draftFields,"",13,Ui.MUTED,false);
        ui.gap(draftFields,4);
        draftSpacing=row(draftFields,"Photo spacing","");
        draftResolution=row(draftFields,"Resolution","");
        ui.gap(desired,10);ui.line(desired);ui.gap(desired,10);
        label(desired,"SD-card estimate",14,Ui.MUTED,true);
        storage=label(desired,"Read camera for free space",18,Ui.INK,true);
        storageDetail=label(desired,"",12,Ui.MUTED,false);
        ui.gap(desired,12);
        primary=ui.button("Install on camera",1,this::primary);ui.full(desired,primary);
        ui.gap(desired,5);
        help=label(desired,"",13,Ui.MUTED,false);
        ui.gap(desired,8);
        edit=ui.button("Edit program",0,this::edit);ui.full(desired,edit);
        ui.gap(desired,4);
        manualGuide=ui.button("Camera setup guide",0,this::showLamaxSetup);
        manualGuide.setVisibility(GONE);ui.full(desired,manualGuide);
        setModel(activity.cameraModel());
        update();
    }

    private TextView label(LinearLayout p,String text,int sp,int color,boolean bold){
        TextView t=ui.text(text,sp,color,bold);ui.full(p,t);return t;
    }
    private ValueRow row(LinearLayout parent,String name,String value){
        LinearLayout r=ui.row();r.setGravity(Gravity.TOP);r.setPadding(0,ui.dp(4),0,ui.dp(4));
        TextView key=ui.text(name,14,Ui.MUTED,false);
        TextView val=ui.text(value,14,Ui.INK,true);val.setGravity(Gravity.END|Gravity.TOP);
        LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,0.44f);left.rightMargin=ui.dp(8);
        r.addView(key,left);r.addView(val,new LinearLayout.LayoutParams(0,-2,0.56f));ui.full(parent,r);
        return new ValueRow(r,val);
    }
    private void setModel(CameraModel next){
        model=next;draft=drafts.load(next);rendered=false;
    }
    void render(CameraModel next,boolean busy,boolean connected,String action){
        if(next!=model)setModel(next);
        ProgramRepository.State snapshot=ProgramRepository.get();
        if(snapshot.model!=model){
            // A probe of the other camera is not a readback for this one.
            return;
        }
        if(rendered&&state==snapshot&&this.busy==busy&&this.connected==connected&&activeOperation.equals(action))return;
        this.state=snapshot;this.busy=busy;this.connected=connected;this.activeOperation=action;
        update();
    }
    private void update(){
        if(state==null||state.model!=model)state=ProgramRepository.get();
        if(state.model!=model)return;
        rendered=true;
        overview=ProgramOverview.from(model,state,draft.program,connected);
        installed.setText(overview.installed);
        installed.setTextColor(overview.installedVerified&&(model==CameraModel.YI||
            state.nativeState!=null&&state.nativeState.running())?Ui.SUCCESS:Ui.INK);
        AutonomousProgram p=state.program;
        actualCadence.setVisibility(p==null?GONE:VISIBLE);
        actualKind.setVisibility(p==null?GONE:VISIBLE);
        actualFields.setVisibility(p==null?GONE:VISIBLE);
        if(p!=null){
            actualCadence.setText(ProgramOverview.cadence(p));
            actualKind.setText(model==CameraModel.LAMAX?"Duration: "+state.actual.getOrDefault("duration","Not reported"):ProgramOverview.pattern(p));
            actualSpacing.set(ProgramOverview.spacing(p));actualSpacing.visible(p.mode!=AutonomousProgram.Mode.CONTINUOUS);
            actualResolution.set(ProgramOverview.resolution(p));
        }
        boot.setText(overview.boot);capture.setText(overview.activity);
        capture.setTextColor(overview.installedVerified&&state.activity==ProgramRepository.Activity.NEW_PHOTOS?Ui.SUCCESS:Ui.INK);
        String check=state.readAt==0?"Not read yet":
            "Last check "+new java.text.SimpleDateFormat("HH:mm",Locale.ROOT).format(new Date(state.readAt));
        if(state.readAt>0&&!overview.fresh)check+=" · not current";
        if(!state.error.isEmpty())check+=" · check failed";
        lastRead.setText(check);
        boolean reading="PROGRAM_CHECK".equals(activeOperation)||"PROBE".equals(activeOperation);
        boolean installing="PROGRAM_INSTALL".equals(activeOperation);
        boolean starting="LAMAX_START".equals(activeOperation),stopping="LAMAX_STOP".equals(activeOperation);
        String status=installing?"Installing and checking the SD file…":starting?"Starting native time-lapse…":
            stopping?"Stopping native time-lapse…":reading?"Reading camera…":busy?"Camera busy":"";
        operation.setText(status);operation.setVisibility(status.isEmpty()?GONE:VISIBLE);
        progress.setVisibility((reading||installing||starting||stopping)?VISIBLE:GONE);
        read.setText(reading?"Checking…":"Check camera");read.setEnabled(!busy);
        details.setEnabled(true);
        boolean same=overview.matching&&overview.installedVerified;
        desiredHeading.setText(same?"Program controls":model==CameraModel.LAMAX?"Time-lapse settings":"Program to install");
        // When identical, the actual values are already visible above. Avoid
        // showing the same four settings again.
        draftFields.setVisibility(same?GONE:VISIBLE);
        draftCadence.setText(ProgramOverview.cadence(draft.program));
        draftKind.setText(ProgramOverview.pattern(draft.program));
        draftSpacing.set(ProgramOverview.spacing(draft.program));draftSpacing.visible(draft.program.mode!=AutonomousProgram.Mode.CONTINUOUS);
        draftResolution.set(ProgramOverview.resolution(draft.program));
        draftLabel.setText(overview.matching?(overview.fresh?(model==CameraModel.LAMAX?"Matches camera settings":"Matches installed program"):"Matches last read"):
            draft.saved?"Saved on phone only":"Default draft · not applied");
        updateStorage();
        edit.setEnabled(!busy);
        // Keep a single install control. The check button above is the one
        // prerequisite action, rather than a second identically acting button.
        boolean needsRead=overview.action==ProgramOverview.Action.READ;
        primary.setText(installing?"Installing…":starting?"Starting…":stopping?"Stopping…":
            needsRead?(model==CameraModel.LAMAX?"Start time-lapse":"Install program"):overview.next);
        primary.setEnabled(!busy&&!needsRead);
        if(overview.action==ProgramOverview.Action.EDIT&&model==CameraModel.YI){
            primary.setText("Install program");primary.setEnabled(false);
        }
        manualGuide.setVisibility(model==CameraModel.LAMAX&&overview.action!=ProgramOverview.Action.MANUAL_GUIDE?VISIBLE:GONE);
        manualGuide.setEnabled(!busy);
        help.setText(overview.reason);
        help.setTextColor(!state.error.isEmpty()||overview.action==ProgramOverview.Action.EDIT?Ui.ERROR:Ui.MUTED);
        if(!state.error.isEmpty())help.setText("Last camera operation failed. See Details.");
    }
    private void updateStorage(){
        double perDay=draft.program.count*86400.0/draft.program.periodSeconds*draft.mb/1000;
        double days=draft.program.days(state.freeBytes,draft.mb);
        String mb=java.math.BigDecimal.valueOf(draft.mb).stripTrailingZeros().toPlainString();
        storage.setText(Double.isFinite(days)?String.format(Locale.ROOT,"%.1f days until full",days):"Free capacity not read");
        storageDetail.setText(String.format(Locale.ROOT,"%.2f GB/day at %s MB/photo",perDay,mb)+
            (Double.isFinite(days)?String.format(Locale.ROOT," · %.1f GB free",state.freeBytes/1e9):"")+
            (state.freeBytes>=0&&!overview.fresh?" (last read)":""));
        storage.setContentDescription(storage.getText()+", storage estimate only, excludes battery runtime");
    }
    private void read(){
        try{activity.requestProgram(activity.cameraRequest("PROGRAM_CHECK"));}
        catch(Exception e){alert("Cannot check camera",e.getMessage());}
    }
    private void edit(){
        final CameraModel editing=model;
        ProgramEditor.show(activity,ui,draft,state,value->{
            // The editor is modal, but still refuse a save against a different profile.
            if(editing!=model)return;
            draft=drafts.save(value.program,value.mb);state=ProgramRepository.get();update();
        });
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
            case EDIT:edit();break;
            case READ:read();break;
        }
    }
    private void confirmLamax(boolean start){
        final String source=state.source;
        final AutonomousProgram p=draft.program;
        if(source.isEmpty())return;
        new AlertDialog.Builder(activity).setTitle(start?"Start camera time-lapse?":"Stop camera time-lapse?")
            .setMessage(start?ProgramOverview.cadence(p)+" · "+ProgramOverview.resolution(p)+
                "\nUnlimited duration. The camera performs capture. Verify photos after disconnecting.":
                "Stops native photo time-lapse on the camera.")
            .setNegativeButton("Cancel",null).setPositiveButton(start?"Start":"Stop",(d,w)->{
                try{
                    activity.requestProgram(activity.cameraRequest(start?"LAMAX_START":"LAMAX_STOP")
                        .putExtra("expected_source",source).putExtra("program_period",p.periodSeconds)
                        .putExtra("resolution",p.resolution));
                }catch(Exception e){alert("Camera command failed",e.getMessage());}
            }).show();
    }
    private void confirmInstall(){
        final AutonomousProgram p=overview.resolved;
        final String source=state.source;
        if(p==null||source.isEmpty())return;
        LinearLayout box=dialogBody();
        label(box,ProgramOverview.cadence(p),20,Ui.INK,true);
        row(box,"Photo spacing",ProgramOverview.spacing(p));row(box,"Resolution",ProgramOverview.resolution(p));
        row(box,"Starts","Next power-on");
        ui.gap(box,10);
        label(box,"The app writes a startup file and changes the camera's boot settings.",14,Ui.MUTED,false);
        ui.gap(box,8);label(box,"Test without the phone before leaving it unattended.",14,Ui.INK,true);
        if(p.mode==AutonomousProgram.Mode.WINDOW)label(box,"Exact frame count is not yet verified.",13,Ui.MUTED,false);
        new AlertDialog.Builder(activity).setTitle("Install on camera?").setView(wrap(box))
            .setNegativeButton("Cancel",null).setPositiveButton("Install",(d,w)->{
                try{
                    activity.requestProgram(activity.cameraRequest("PROGRAM_INSTALL").putExtra("program_mode",p.mode.name())
                        .putExtra("program_count",p.count).putExtra("program_gap",p.gapMs)
                        .putExtra("program_period",p.periodSeconds).putExtra("resolution",p.resolution)
                        .putExtra("program_burst",p.burst).putExtra("expected_source",source));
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
        AutonomousProgram p=draft.program;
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
