package cz.actioncam;

import android.app.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/** A short-lived editor. Cancel never changes the phone draft or the camera. */
final class ProgramEditor {
    private static final String CURRENT="Keep current resolution";
    private static final String NO_BURST="Read camera for burst sizes";
    private static final String[] MODES={"Photo groups (test first)","Repeated burst","Continuous photos"};
    private final MainActivity activity;
    private final Ui ui;
    private final ProgramRepository.State camera;
    private final Consumer<ProgramDraftStore.Draft> onSave;
    private final CameraModel model;
    private final Spinner mode,burst,gap,interval,resolution;
    private final EditText count,period,mb;
    private final LinearLayout groupFields,burstFields,periodFields,intervalFields,advanced;
    private final TextView modeHint,error;
    private final AlertDialog dialog;
    private boolean ready;
    private ProgramDraftStore.Draft value;

    static void show(MainActivity activity,Ui ui,ProgramDraftStore.Draft draft,ProgramRepository.State camera,
                     Consumer<ProgramDraftStore.Draft> save){
        new ProgramEditor(activity,ui,draft,camera,save).open();
    }
    private ProgramEditor(MainActivity activity,Ui ui,ProgramDraftStore.Draft draft,ProgramRepository.State camera,
                          Consumer<ProgramDraftStore.Draft> save){
        this.activity=activity;this.ui=ui;this.camera=camera;onSave=save;
        AutonomousProgram p=draft.program;model=p.model;
        LinearLayout form=ui.column();form.setPadding(ui.dp(24),ui.dp(4),ui.dp(24),ui.dp(16));
        boolean lamax=model==CameraModel.LAMAX;
        LinearLayout patternField=ui.column();ui.full(form,patternField);
        mode=choice(patternField,"Capture pattern",lamax?Collections.singletonList(MODES[2]):Arrays.asList(MODES));
        patternField.setVisibility(lamax?View.GONE:View.VISIBLE);
        if(lamax)label(form,"Continuous photo time-lapse",18,Ui.INK);
        mode.setSelection(lamax?0:p.mode==AutonomousProgram.Mode.WINDOW?0:p.mode==AutonomousProgram.Mode.BURST?1:2);
        modeHint=label(form,"",13,Ui.MUTED);
        ui.gap(form,10);
        groupFields=ui.column();ui.full(form,groupFields);
        count=number(groupFields,"Photos per group",Integer.toString(p.mode==AutonomousProgram.Mode.WINDOW?p.count:4),false);
        gap=choice(groupFields,"Spacing between photos",intervals(false,p));
        pick(gap,seconds(p.mode==AutonomousProgram.Mode.WINDOW?p.gapMs:500));
        burstFields=ui.column();ui.full(form,burstFields);
        List<String> burstValues=new ArrayList<>();
        if(camera.model==model)for(String b:camera.options.getOrDefault("burst_capture_number",Collections.emptyList()))
            if(AutonomousProgram.burstCount(b)>0)burstValues.add(b);
        if(!p.burst.isEmpty()&&!burstValues.contains(p.burst))burstValues.add(p.burst);
        if(burstValues.isEmpty())burstValues.add(NO_BURST);
        burst=choice(burstFields,"Burst size",burstValues);
        pick(burst,p.burst);
        periodFields=ui.column();ui.full(form,periodFields);
        period=number(periodFields,"Repeat group every (seconds)",Integer.toString(p.mode==AutonomousProgram.Mode.CONTINUOUS?60:p.periodSeconds),false);
        intervalFields=ui.column();ui.full(form,intervalFields);
        interval=choice(intervalFields,"Photo interval",intervals(true,p));
        pick(interval,seconds(p.mode==AutonomousProgram.Mode.CONTINUOUS?p.gapMs:lamax?20000:60000));
        ui.gap(form,12);
        List<String> sizes=new ArrayList<>();sizes.add(CURRENT);
        if(camera.model==model)sizes.addAll(camera.options.getOrDefault("photo_size",Collections.emptyList()));
        if(lamax&&sizes.size()==1&&camera.nativeState==null)sizes.addAll(Arrays.asList("12 MP","8 MP","5 MP","2 MP"));
        if(!p.resolution.isEmpty()&&!sizes.contains(p.resolution))sizes.add(p.resolution);
        resolution=choice(form,"Photo resolution",sizes);pick(resolution,p.resolution.isEmpty()?CURRENT:p.resolution);
        ui.gap(form,8);
        advanced=ui.column();advanced.setVisibility(View.GONE);
        Button more=ui.button("Storage estimate settings",0,()->advanced.setVisibility(advanced.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
        ui.full(form,more);ui.full(form,advanced);ui.gap(advanced,4);
        mb=number(advanced,"Assumed MB per photo",Double.toString(draft.mb),true);
        label(advanced,"Change this estimate when resolution or photo quality changes.",13,Ui.MUTED);
        ui.gap(form,10);
        error=label(form,"",13,Ui.ERROR);error.setVisibility(View.GONE);
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(false);scroll.addView(form);
        dialog=new AlertDialog.Builder(activity).setTitle("Edit program").setView(scroll)
            .setNegativeButton("Cancel",null).setPositiveButton("Save draft",null).create();
        TextWatcher watcher=new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int b,int c){refresh();}
            public void afterTextChanged(Editable e){}
        };
        for(EditText f:Arrays.asList(count,period,mb))f.addTextChangedListener(watcher);
        AdapterView.OnItemSelectedListener listen=new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){refresh();}
            public void onNothingSelected(AdapterView<?> p){}
        };
        for(Spinner f:Arrays.asList(mode,burst,gap,interval,resolution))f.setOnItemSelectedListener(listen);
    }
    private void open(){
        dialog.show();ready=true;refresh();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            refresh();
            if(value!=null){onSave.accept(value);dialog.dismiss();}
        });
    }
    private TextView label(LinearLayout parent,String text,int sp,int color){
        TextView t=ui.text(text,sp,color,false);ui.full(parent,t);return t;
    }
    private Spinner choice(LinearLayout parent,String name,List<String> items){
        TextView text=label(parent,name,14,Ui.MUTED);
        Spinner s=new Spinner(activity);s.setId(View.generateViewId());text.setLabelFor(s.getId());
        s.setMinimumHeight(ui.dp(48));s.setPadding(ui.dp(4),0,ui.dp(4),0);
        ArrayAdapter<String> a=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_item,new ArrayList<>(items));
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);
        ui.full(parent,s);ui.gap(parent,6);return s;
    }
    private EditText number(LinearLayout parent,String name,String initial,boolean decimal){
        TextView t=label(parent,name,14,Ui.MUTED);
        EditText e=ui.field(initial,InputType.TYPE_CLASS_NUMBER|(decimal?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        e.setId(View.generateViewId());t.setLabelFor(e.getId());ui.full(parent,e);ui.gap(parent,8);return e;
    }
    private static String seconds(int ms){
        return java.math.BigDecimal.valueOf(ms,3).stripTrailingZeros().toPlainString()+" s";
    }
    private List<String> intervals(boolean continuous,AutonomousProgram p){
        int[] allowed=model==CameraModel.LAMAX?new int[]{2000,3000,5000,10000,20000,30000,60000}:
            new int[]{500,1000,2000,5000,10000,30000,60000};
        ArrayList<String> list=new ArrayList<>();
        List<String> reported=camera.model==model?camera.options.getOrDefault("precise_cont_time",Collections.emptyList()):Collections.emptyList();
        List<String> lamaxReported=camera.model==model?camera.options.get("lamax_intervals"):null;
        for(int ms:allowed){
            if(continuous&&ms<2000)continue;
            if(model==CameraModel.LAMAX&&lamaxReported!=null&&!lamaxReported.contains(Integer.toString(ms/1000))&&p.gapMs!=ms)continue;
            if(model==CameraModel.YI&&!reported.isEmpty()){
                try{AutonomousProgram.intervalOption(ms,reported);}catch(IllegalArgumentException ex){
                    if(p.gapMs!=ms)continue;
                }
            }
            list.add(seconds(ms));
        }
        // A saved setting is shown even if a fresh option list no longer supports it.
        if(list.isEmpty())list.add(seconds(continuous?2000:500));
        return list;
    }
    private String selected(Spinner s){return String.valueOf(s.getSelectedItem());}
    private void pick(Spinner s,String value){
        for(int i=0;i<s.getCount();i++)if(value.equals(s.getItemAtPosition(i))){s.setSelection(i,false);return;}
        s.setSelection(0,false);
    }
    private int millis(Spinner s){
        return new java.math.BigDecimal(selected(s).replace(" s","")).multiply(java.math.BigDecimal.valueOf(1000)).intValueExact();
    }
    private int integer(EditText e){return Integer.parseInt(e.getText().toString().trim());}
    private AutonomousProgram.Mode mode(){
        if(model==CameraModel.LAMAX||mode.getSelectedItemPosition()==2)return AutonomousProgram.Mode.CONTINUOUS;
        return mode.getSelectedItemPosition()==1?AutonomousProgram.Mode.BURST:AutonomousProgram.Mode.WINDOW;
    }
    private void refresh(){
        if(!ready)return;
        AutonomousProgram.Mode kind=mode();
        groupFields.setVisibility(kind==AutonomousProgram.Mode.WINDOW?View.VISIBLE:View.GONE);
        burstFields.setVisibility(kind==AutonomousProgram.Mode.BURST?View.VISIBLE:View.GONE);
        periodFields.setVisibility(kind!=AutonomousProgram.Mode.CONTINUOUS?View.VISIBLE:View.GONE);
        intervalFields.setVisibility(kind==AutonomousProgram.Mode.CONTINUOUS?View.VISIBLE:View.GONE);
        mode.setEnabled(model!=CameraModel.LAMAX);
        modeHint.setText(model==CameraModel.LAMAX?"Native camera capture, not a phone timer.":
            kind==AutonomousProgram.Mode.WINDOW?"Frame count is a target until tested.":
            kind==AutonomousProgram.Mode.BURST?"Uses the camera's own burst size.":"One photo at each interval.");
        value=null;
        try{
            String size=selected(resolution);if(CURRENT.equals(size))size="";
            AutonomousProgram p;
            if(kind==AutonomousProgram.Mode.CONTINUOUS){
                int ms=millis(interval);p=new AutonomousProgram(model,kind,1,ms,ms/1000,size,"");
            }else if(kind==AutonomousProgram.Mode.BURST){
                String b=selected(burst);
                if(NO_BURST.equals(b))throw new IllegalArgumentException("Read the camera to get burst options.");
                p=new AutonomousProgram(model,kind,AutonomousProgram.burstCount(b),0,integer(period),size,b);
            }else p=new AutonomousProgram(model,kind,integer(count),millis(gap),integer(period),size,"");
            value=new ProgramDraftStore.Draft(p,Double.parseDouble(mb.getText().toString().trim()),true);
            error.setVisibility(View.GONE);
        }catch(RuntimeException e){
            error.setText(e instanceof NumberFormatException||e instanceof ArithmeticException?"Enter valid numbers.":
                e.getMessage()==null?"Check program settings.":e.getMessage());error.setVisibility(View.VISIBLE);
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(value!=null);
    }
}
