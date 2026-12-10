package cz.actioncam;

import android.app.TimePickerDialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/** Two capture schedules with one shared cadence. Edits save a phone draft,
 * never write the camera. Less common photo controls stay in Advanced. */
final class ProgramEditor extends LinearLayout {
    private static final String CURRENT="Keep camera resolution", NO_BURST="Check camera for burst sizes";
    private final MainActivity activity;
    private final Ui ui;
    private final CameraModel model;
    private final Consumer<AutonomousProgram> onChange;
    private final RadioGroup scheduleChoice,patternChoice;
    private final RadioButton continuous,scheduled,single,group,nativeBurst;
    private final LinearLayout windowBox,windowRows,groupFields,burstFields,periodFields,intervalFields,advancedFields,gapFields;
    private final List<int[]> windows=new ArrayList<>();
    private final List<View> inputs=new ArrayList<>(),windowInputs=new ArrayList<>();
    private final Spinner gap,burst,interval,resolution;
    private final EditText count,period;
    private final TextView modeNote,patternNote,error,periodLabel,advancedSummary;
    private final Button addWindow,advanced;
    private final DayStrip strip;
    private ProgramRepository.State camera;
    private AutonomousProgram value;
    private boolean loading=true,editable=true,expanded;
    ProgramEditor(MainActivity activity,Ui ui,AutonomousProgram p,DailySchedule rememberedHours,
                  ProgramRepository.State camera,Consumer<AutonomousProgram> onChange){
        super(activity);this.activity=activity;this.ui=ui;model=p.model;this.camera=camera;this.onChange=onChange;
        setOrientation(VERTICAL);
        boolean yi=model==CameraModel.YI;
        section("Capture mode");
        scheduleChoice=radios();
        scheduled=radio(scheduleChoice,yi?"Scheduled · working hours":"Scheduled · unavailable on X6");
        continuous=radio(scheduleChoice,"Continuous · all day");
        scheduleChoice.check(p.schedule.scheduled()?scheduled.getId():continuous.getId());
        ui.full(this,scheduleChoice);
        modeNote=label(this,"",13,Ui.MUTED,false);
        ui.gap(this,16);

        groupFields=ui.column();ui.full(this,groupFields);
        count=number(groupFields,"Photos per group",Integer.toString(p.mode==AutonomousProgram.Mode.WINDOW?p.count:4),false);
        periodFields=ui.column();ui.full(this,periodFields);
        periodLabel=label(periodFields,"Repeat every (minutes)",14,Ui.MUTED,true);
        period=number(periodFields,null,CadenceInput.formatMinutes(p.periodSeconds),true);
        periodLabel.setLabelFor(period.getId());
        intervalFields=ui.column();ui.full(this,intervalFields);
        interval=choice(intervalFields,"Take a photo every",Collections.singletonList("20 s"));
        patternNote=label(this,"",13,Ui.MUTED,false);

        windowBox=ui.column();ui.full(this,windowBox);
        ui.gap(windowBox,16);
        label(windowBox,"Working hours · every day",17,Ui.INK,true);
        strip=new DayStrip(activity,ui);windowBox.addView(strip,new LayoutParams(-1,ui.dp(46)));
        LinearLayout headings=ui.row();
        ui.half(headings,ui.text("From",13,Ui.MUTED,true),true);
        ui.half(headings,ui.text("Until",13,Ui.MUTED,true),false);
        headings.addView(new View(activity),new LayoutParams(ui.dp(48),1));
        ui.full(windowBox,headings);
        windowRows=ui.column();ui.full(windowBox,windowRows);
        DailySchedule hours=p.schedule.scheduled()?p.schedule:rememberedHours;
        if(hours!=null)for(DailySchedule.Window w:hours.windows)windows.add(new int[]{w.start,w.end});
        if(windows.isEmpty())windows.add(new int[]{7*60,19*60});
        addWindow=ui.button("Add working hours",0,this::addWindow);ui.full(windowBox,addWindow);
        label(windowBox,"Outside these hours, no new groups start. A group already started may finish.",13,Ui.MUTED,false);
        label(windowBox,"If the camera loses its clock, capture continues all day. Daily scheduling still needs a camera test.",13,Ui.MUTED,false);
        ui.gap(this,16);

        advanced=ui.button("Advanced photo settings",0,this::toggleAdvanced);ui.full(this,advanced);
        advancedSummary=label(this,"",13,Ui.MUTED,false);
        advancedFields=ui.column();advancedFields.setVisibility(GONE);ui.full(this,advancedFields);
        ui.gap(advancedFields,8);
        label(advancedFields,"Photo pattern",14,Ui.MUTED,true);
        patternChoice=radios();
        group=radio(patternChoice,"Photo groups");
        single=radio(patternChoice,"One photo");
        nativeBurst=radio(patternChoice,"Camera burst");
        group.setVisibility(yi?VISIBLE:GONE);nativeBurst.setVisibility(yi?VISIBLE:GONE);
        patternChoice.check(p.mode==AutonomousProgram.Mode.WINDOW?group.getId():
            p.mode==AutonomousProgram.Mode.BURST?nativeBurst.getId():single.getId());
        ui.full(advancedFields,patternChoice);
        gapFields=ui.column();ui.full(advancedFields,gapFields);
        gap=choice(gapFields,"Spacing between photos",Collections.singletonList("0.5 s"));
        burstFields=ui.column();ui.full(advancedFields,burstFields);
        burst=choice(burstFields,"Camera burst size",Collections.singletonList(NO_BURST));
        resolution=choice(advancedFields,"Photo resolution",Collections.singletonList(CURRENT));
        if(yi)label(advancedFields,"Scheduled hours use the camera clock. Reapply the schedule after a time-zone or daylight-saving change.",13,Ui.MUTED,false);
        error=label(this,"",14,Ui.ERROR,false);error.setVisibility(GONE);

        updateChoices(p.resolution.isEmpty()?CURRENT:p.resolution,p.burst,
            seconds(p.mode==AutonomousProgram.Mode.WINDOW?p.gapMs:500),
            seconds(model==CameraModel.LAMAX?p.gapMs:60000));
        rebuildWindows();
        TextWatcher text=new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){changed();}
            public void afterTextChanged(Editable e){}
        };
        count.addTextChangedListener(text);period.addTextChangedListener(text);
        AdapterView.OnItemSelectedListener listen=new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id){changed();}
            public void onNothingSelected(AdapterView<?> parent){}
        };
        for(Spinner f:Arrays.asList(gap,burst,interval,resolution))f.setOnItemSelectedListener(listen);
        scheduleChoice.setOnCheckedChangeListener((g,id)->changed());
        patternChoice.setOnCheckedChangeListener((g,id)->changed());
        loading=false;refresh(false);
    }
    private void section(String text){label(this,text,17,Ui.INK,true);ui.gap(this,4);}
    private TextView label(LinearLayout p,String text,int sp,int color,boolean bold){
        TextView t=ui.text(text,sp,color,bold);ui.full(p,t);return t;
    }
    private RadioGroup radios(){RadioGroup r=new RadioGroup(activity);r.setOrientation(VERTICAL);return r;}
    private RadioButton radio(RadioGroup parent,String text){
        RadioButton r=new RadioButton(activity);r.setId(View.generateViewId());r.setText(text);r.setTextSize(15);
        r.setTextColor(Ui.INK);r.setButtonTintList(new ColorStateList(
            new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{android.R.attr.state_checked},new int[]{}},
            new int[]{Ui.MUTED,Ui.ACCENT,Ui.MUTED}));
        r.setMinimumHeight(ui.dp(48));r.setPadding(ui.dp(4),ui.dp(4),ui.dp(4),ui.dp(4));
        parent.addView(r,new RadioGroup.LayoutParams(-1,-2));inputs.add(r);return r;
    }
    private EditText number(LinearLayout p,String title,String initial,boolean decimal){
        TextView t=title==null?null:label(p,title,14,Ui.MUTED,true);
        EditText e=ui.field(initial,InputType.TYPE_CLASS_NUMBER|(decimal?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        e.setId(View.generateViewId());
        if(t!=null)t.setLabelFor(e.getId());
        ui.full(p,e);inputs.add(e);return e;
    }
    private Spinner choice(LinearLayout p,String title,List<String> items){
        TextView t=title==null?null:label(p,title,14,Ui.MUTED,true);
        Spinner s=new Spinner(activity);s.setId(View.generateViewId());s.setMinimumHeight(ui.dp(48));
        if(t!=null)t.setLabelFor(s.getId());
        ui.full(p,s);values(s,items,items.get(0));inputs.add(s);return s;
    }
    private void values(Spinner s,List<String> items,String wanted){
        ArrayList<String> all=new ArrayList<>(new LinkedHashSet<>(items));
        if(wanted!=null&&!wanted.isEmpty()&&!all.contains(wanted))all.add(wanted);
        if(all.isEmpty())all.add("Not reported");
        ArrayAdapter<String> a=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_item,all);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);
        int i=all.indexOf(wanted);s.setSelection(Math.max(0,i),false);
    }
    private static String seconds(int ms){return java.math.BigDecimal.valueOf(ms,3).stripTrailingZeros().toPlainString()+" s";}
    private List<String> timings(boolean singlePhoto){
        int[] allowed=model==CameraModel.LAMAX?new int[]{2000,3000,5000,10000,20000,30000,60000}:
            new int[]{500,1000,2000,5000,10000,30000,60000};
        ArrayList<String> list=new ArrayList<>();
        List<String> reported=camera.options.getOrDefault("precise_cont_time",Collections.emptyList());
        List<String> lamax=camera.options.get("lamax_intervals");
        for(int ms:allowed){
            if(singlePhoto&&ms<2000)continue;
            if(model==CameraModel.LAMAX&&lamax!=null&&!lamax.contains(Integer.toString(ms/1000)))continue;
            if(model==CameraModel.YI&&!reported.isEmpty())try{AutonomousProgram.intervalOption(ms,reported);}
            catch(IllegalArgumentException ex){continue;}
            list.add(seconds(ms));
        }
        return list;
    }
    private String selected(Spinner s){Object v=s.getSelectedItem();return v==null?"":v.toString();}
    private void updateChoices(String size,String burstValue,String gapValue,String intervalValue){
        boolean prior=loading;loading=true;
        ArrayList<String> sizes=new ArrayList<>();sizes.add(CURRENT);
        String actual=camera.actual.getOrDefault("photo_size","");
        if(!actual.isEmpty())sizes.add(actual);
        sizes.addAll(camera.options.getOrDefault("photo_size",Collections.emptyList()));
        if(model==CameraModel.LAMAX&&camera.nativeState==null&&sizes.size()==1)
            sizes.addAll(Arrays.asList("12 MP","8 MP","5 MP","2 MP"));
        values(resolution,sizes,size);
        ArrayList<String> bursts=new ArrayList<>();
        for(String b:camera.options.getOrDefault("burst_capture_number",Collections.emptyList()))
            if(AutonomousProgram.burstCount(b)>0)bursts.add(b);
        if(bursts.isEmpty())bursts.add(NO_BURST);
        values(burst,bursts,NO_BURST.equals(burstValue)&&!bursts.contains(NO_BURST)?"":burstValue);
        values(gap,timings(false),gapValue);
        values(interval,timings(true),intervalValue);
        loading=prior;
    }
    void cameraChanged(ProgramRepository.State state){
        boolean same=camera.options.equals(state.options)&&Objects.equals(camera.actual.get("photo_size"),state.actual.get("photo_size"));
        camera=state;
        if(!same)updateChoices(selected(resolution),selected(burst),selected(gap),selected(interval));
        refresh(false);
    }
    AutonomousProgram value(){return value;}
    DailySchedule workingHours(){
        try{
            if(windows.isEmpty())return null;
            ArrayList<DailySchedule.Window> list=new ArrayList<>();
            for(int[] w:windows)list.add(new DailySchedule.Window(w[0],w[1]));
            return new DailySchedule(list);
        }catch(IllegalArgumentException e){return null;}
    }
    void editable(boolean enabled){
        editable=enabled;
        for(View v:inputs)v.setEnabled(enabled);
        scheduled.setEnabled(enabled&&model==CameraModel.YI);
        for(View v:windowInputs)v.setEnabled(enabled);
        for(int i=2;i<windowInputs.size();i+=3)windowInputs.get(i).setEnabled(enabled&&windows.size()>1);
        addWindow.setEnabled(enabled&&windows.size()<DailySchedule.MAX_WINDOWS);
    }
    private void rebuildWindows(){
        windowRows.removeAllViews();windowInputs.clear();
        for(int i=0;i<windows.size();i++){
            int index=i;int[] w=windows.get(i);
            LinearLayout row=ui.row();
            Button start=ui.button(DailySchedule.time(w[0]),0,()->pickTime(index,0));
            Button end=ui.button(DailySchedule.time(w[1]),0,()->pickTime(index,1));
            start.setContentDescription("Working hours "+(i+1)+" start "+DailySchedule.time(w[0]));
            end.setContentDescription("Working hours "+(i+1)+" end "+DailySchedule.time(w[1]));
            ui.half(row,start,true);ui.half(row,end,false);
            Button remove=ui.button("−",0,()->{if(windows.size()>1){windows.remove(index);rebuildWindows();changed();}});
            remove.setContentDescription("Remove working hours "+(i+1));remove.setPadding(0,0,0,0);
            LinearLayout.LayoutParams lp=new LayoutParams(ui.dp(48),-2);lp.leftMargin=ui.dp(4);row.addView(remove,lp);
            windowInputs.add(start);windowInputs.add(end);windowInputs.add(remove);ui.full(windowRows,row);ui.gap(windowRows,4);
        }
        editable(editable);
    }
    private void pickTime(int index,int side){
        if(!editable)return;
        int value=windows.get(index)[side];
        new TimePickerDialog(activity,(v,h,m)->{
            if(!editable||index>=windows.size())return;
            windows.get(index)[side]=h*60+m;rebuildWindows();changed();
        },value/60,value%60,true).show();
    }
    private void addWindow(){
        if(!editable||windows.size()>=DailySchedule.MAX_WINDOWS)return;
        boolean[] used=new boolean[1440];
        for(int[] w:windows)if(w[0]!=w[1])for(int i=w[0];i!=w[1];i=(i+1)%1440)used[i]=true;
        int start=0;while(start<1440&&used[start])start++;
        if(start>=1440)return;
        int end=start+1;while(end<1440&&!used[end]&&end-start<60)end++;
        if(start==0&&end==1440)end=60;
        windows.add(new int[]{start,end%1440});rebuildWindows();changed();
    }
    private void toggleAdvanced(){
        expanded=!expanded;advancedFields.setVisibility(expanded?VISIBLE:GONE);
        advanced.setText(expanded?"Hide advanced photo settings":"Advanced photo settings");
        advancedSummary.setVisibility(expanded?GONE:VISIBLE);
    }
    private boolean scheduled(){return model==CameraModel.YI&&scheduleChoice.getCheckedRadioButtonId()==scheduled.getId();}
    private AutonomousProgram.Mode pattern(){
        if(model==CameraModel.LAMAX||patternChoice.getCheckedRadioButtonId()==single.getId())return AutonomousProgram.Mode.CONTINUOUS;
        return patternChoice.getCheckedRadioButtonId()==group.getId()?AutonomousProgram.Mode.WINDOW:AutonomousProgram.Mode.BURST;
    }
    private static int integer(EditText e){return Integer.parseInt(e.getText().toString().trim());}
    private int millis(Spinner s){return new java.math.BigDecimal(selected(s).replace(" s","")).multiply(java.math.BigDecimal.valueOf(1000)).intValueExact();}
    private void changed(){if(!loading)refresh(true);}
    private void refresh(boolean notify){
        boolean daily=scheduled(),yi=model==CameraModel.YI;
        AutonomousProgram.Mode mode=pattern();
        modeNote.setText(daily?"Start photo groups during your working hours.":yi?
            "Repeat capture all day, including overnight.":"Take photos all day. Capture continues without the phone.");
        windowBox.setVisibility(daily?VISIBLE:GONE);
        groupFields.setVisibility(mode==AutonomousProgram.Mode.WINDOW?VISIBLE:GONE);
        gapFields.setVisibility(mode==AutonomousProgram.Mode.WINDOW?VISIBLE:GONE);
        burstFields.setVisibility(mode==AutonomousProgram.Mode.BURST?VISIBLE:GONE);
        periodFields.setVisibility(yi?VISIBLE:GONE);
        intervalFields.setVisibility(yi?GONE:VISIBLE);
        periodLabel.setText(mode==AutonomousProgram.Mode.CONTINUOUS?"Take a photo every (minutes)":"Repeat every (minutes)");
        patternNote.setText(mode==AutonomousProgram.Mode.WINDOW?"Photo count is a target until tested on the camera.":
            mode==AutonomousProgram.Mode.BURST?"Camera burst: "+selected(burst)+". Change it in Advanced.":"One photo at each interval.");
        advancedSummary.setText((mode==AutonomousProgram.Mode.WINDOW?selected(gap)+" between photos":
            mode==AutonomousProgram.Mode.BURST?"Camera burst":"One photo")+" · "+selected(resolution));
        value=null;
        try{
            DailySchedule schedule=DailySchedule.ALL_DAY;
            if(daily){
                schedule=workingHours();
                if(schedule==null)throw new IllegalArgumentException("Working hours must have different start and end times and must not overlap.");
            }
            strip.setSchedule(schedule);
            String size=selected(resolution);if(CURRENT.equals(size))size="";
            int sec=yi?CadenceInput.parseMinutes(period.getText().toString()):millis(interval)/1000;
            String b=mode==AutonomousProgram.Mode.BURST?selected(burst):"";
            if(NO_BURST.equals(b))throw new IllegalArgumentException("Open Advanced and check the camera to read its burst sizes.");
            int n=mode==AutonomousProgram.Mode.WINDOW?integer(count):mode==AutonomousProgram.Mode.BURST?AutonomousProgram.burstCount(b):1;
            int ms=mode==AutonomousProgram.Mode.WINDOW?millis(gap):mode==AutonomousProgram.Mode.CONTINUOUS?Math.multiplyExact(sec,1000):0;
            if(mode==AutonomousProgram.Mode.WINDOW){
                if(n<2||n>100)throw new IllegalArgumentException("Use 2 to 100 photos per group. For one photo, change Photo pattern in Advanced.");
                long duration=(long)n*ms;
                if(duration%1000!=0)throw new IllegalArgumentException("At 0.5 s spacing, use an even photo count, or choose 1 s spacing in Advanced.");
                if(duration+10000L>sec*1000L)throw new IllegalArgumentException("This group needs at least "+CadenceInput.formatMinutes((int)(duration/1000+10))+" minutes between starts.");
            }
            if(yi&&mode==AutonomousProgram.Mode.CONTINUOUS){
                if(!daily&&!Arrays.asList(2,5,10,30,60).contains(sec))
                    throw new IllegalArgumentException("All-day single photos support 2, 5, 10, 30 or 60 seconds. Choose Photo groups in Advanced for longer intervals.");
                if(daily&&sec<10)throw new IllegalArgumentException("Scheduled single photos need at least 10 seconds (0.166667 minutes).");
            }
            value=new AutonomousProgram(model,mode,n,ms,sec,size,b,schedule,"");
            error.setVisibility(GONE);
        }catch(RuntimeException e){
            if(daily)strip.setSchedule(workingHours());
            error.setText(e instanceof NumberFormatException||e instanceof ArithmeticException?"Enter valid positive numbers.":
                e.getMessage()==null?"Check capture settings.":e.getMessage());error.setVisibility(VISIBLE);
        }
        editable(editable);
        if(notify)onChange.accept(value);
    }

    /** A compact 24-hour ruler. All information is also available as text. */
    private static final class DayStrip extends View{
        final Ui ui;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        DailySchedule schedule=DailySchedule.ALL_DAY;
        DayStrip(android.content.Context c,Ui ui){super(c);this.ui=ui;}
        void setSchedule(DailySchedule schedule){this.schedule=schedule;setContentDescription(schedule==null?"Invalid schedule":schedule.label());invalidate();}
        @Override protected void onDraw(Canvas c){
            float left=ui.dp(2),right=getWidth()-ui.dp(2),w=right-left;
            paint.setColor(Ui.FIELD);c.drawRoundRect(left,ui.dp(5),right,ui.dp(17),ui.dp(4),ui.dp(4),paint);
            paint.setColor(Ui.ACCENT);
            for(int i=0;i<1440;i++)if(schedule!=null&&schedule.active(i))c.drawRect(left+w*i/1440f,ui.dp(5),left+w*(i+1)/1440f,ui.dp(17),paint);
            paint.setColor(Ui.MUTED);paint.setTextSize(11*getResources().getDisplayMetrics().scaledDensity);
            String[] ticks={"00:00","06:00","12:00","18:00","24:00"};
            for(int i=0;i<ticks.length;i++){
                paint.setTextAlign(i==0?Paint.Align.LEFT:i==4?Paint.Align.RIGHT:Paint.Align.CENTER);
                c.drawText(ticks[i],left+w*i/4,ui.dp(36),paint);
            }
        }
    }
}
