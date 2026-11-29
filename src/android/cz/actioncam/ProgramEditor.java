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

/** In-place draft form. No modal editor, no camera writes. A valid change is
 * immediately saved to phone preferences by the parent. */
final class ProgramEditor extends LinearLayout {
    private static final String CURRENT="Keep camera resolution", NO_BURST="Check camera for burst sizes";
    private final MainActivity activity;
    private final Ui ui;
    private final CameraModel model;
    private final Consumer<AutonomousProgram> onChange;
    private final RadioGroup scheduleChoice,patternChoice;
    private final RadioButton continuous,scheduled,single,group,nativeBurst;
    private final LinearLayout windowBox,windowRows,groupFields,burstFields,periodFields,intervalFields;
    private final List<int[]> windows=new ArrayList<>();
    private final List<View> inputs=new ArrayList<>(),windowInputs=new ArrayList<>();
    private final Spinner gap,burst,interval,resolution;
    private final EditText count,period;
    private final TextView clockNote,patternNote,error,intervalLabel,periodLabel;
    private final Button addWindow;
    private final DayStrip strip;
    private ProgramRepository.State camera;
    private AutonomousProgram value;
    private boolean loading=true,editable=true;
    ProgramEditor(MainActivity activity,Ui ui,AutonomousProgram p,ProgramRepository.State camera,
                  Consumer<AutonomousProgram> onChange){
        super(activity);this.activity=activity;this.ui=ui;model=p.model;this.camera=camera;this.onChange=onChange;
        setOrientation(VERTICAL);
        boolean yi=model==CameraModel.YI;
        section("When to capture");
        scheduleChoice=radios();
        continuous=radio(scheduleChoice,"Continuous (24 h/day)");
        scheduled=radio(scheduleChoice,yi?"Scheduled (daily time windows)":"Scheduled (not supported on X6)");
        scheduleChoice.check(p.schedule.scheduled()?scheduled.getId():continuous.getId());
        ui.full(this,scheduleChoice);
        windowBox=ui.column();ui.full(this,windowBox);
        strip=new DayStrip(activity,ui);windowBox.addView(strip,new LayoutParams(-1,ui.dp(46)));
        LinearLayout headings=ui.row();
        ui.half(headings,ui.text("Start",13,Ui.MUTED,true),true);
        ui.half(headings,ui.text("End",13,Ui.MUTED,true),false);
        // Same reserved width as the Remove button in each window.
        headings.addView(new View(activity),new LayoutParams(ui.dp(48),1));
        ui.full(windowBox,headings);
        windowRows=ui.column();ui.full(windowBox,windowRows);
        for(DailySchedule.Window w:p.schedule.windows)windows.add(new int[]{w.start,w.end});
        if(windows.isEmpty())windows.add(new int[]{7*60,19*60});
        addWindow=ui.button("Add time window",0,this::addWindow);ui.full(windowBox,addWindow);
        clockNote=label(windowBox,"Outside windows: no new groups.\nInvalid clock: capture all day.\nDaily mode is experimental (no automatic DST).",13,Ui.MUTED,false);
        if(!yi)label(this,"Native capture continues without the phone after it starts.",13,Ui.MUTED,false);
        ui.gap(this,14);
        section("How many photos");
        patternChoice=radios();
        single=radio(patternChoice,yi?"One photo per interval":"One photo per interval (X6)");
        group=radio(patternChoice,"Repeating photo groups");
        nativeBurst=radio(patternChoice,"Repeating native burst");
        group.setVisibility(yi?VISIBLE:GONE);nativeBurst.setVisibility(yi?VISIBLE:GONE);
        patternChoice.check(p.mode==AutonomousProgram.Mode.WINDOW?group.getId():
            p.mode==AutonomousProgram.Mode.BURST?nativeBurst.getId():single.getId());
        ui.full(this,patternChoice);

        groupFields=ui.column();ui.full(this,groupFields);
        LinearLayout pair=ui.row();pair.setGravity(Gravity.TOP);
        LinearLayout first=ui.column(),second=ui.column();ui.half(pair,first,true);ui.half(pair,second,false);
        count=number(first,"Photos per group",Integer.toString(p.mode==AutonomousProgram.Mode.WINDOW?p.count:4));
        gap=choice(second,"Photo spacing",Collections.singletonList("0.5 s"));
        ui.full(groupFields,pair);
        burstFields=ui.column();ui.full(this,burstFields);
        burst=choice(burstFields,"Camera burst size",Collections.singletonList(NO_BURST));

        periodFields=ui.column();ui.full(this,periodFields);
        periodLabel=label(periodFields,"Repeat group every (seconds)",14,Ui.MUTED,true);
        period=number(periodFields,null,Integer.toString(p.periodSeconds));
        periodLabel.setLabelFor(period.getId());
        intervalFields=ui.column();ui.full(this,intervalFields);
        intervalLabel=label(intervalFields,"Photo interval",14,Ui.MUTED,true);
        interval=choice(intervalFields,null,Collections.singletonList("20 s"));
        intervalLabel.setLabelFor(interval.getId());
        patternNote=label(this,"",13,Ui.MUTED,false);
        ui.gap(this,12);
        resolution=choice(this,"Photo resolution",Collections.singletonList(CURRENT));
        error=label(this,"",14,Ui.ERROR,false);error.setVisibility(GONE);

        updateChoices(p.resolution.isEmpty()?CURRENT:p.resolution,p.burst,
            seconds(p.mode==AutonomousProgram.Mode.WINDOW?p.gapMs:500),
            seconds(p.mode==AutonomousProgram.Mode.CONTINUOUS&&(!p.schedule.scheduled()||p.periodSeconds<=60)?p.gapMs:yi?60000:20000));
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
        r.setMinimumHeight(ui.dp(48));r.setPadding(ui.dp(4),0,ui.dp(4),0);
        parent.addView(r,new RadioGroup.LayoutParams(-1,-2));inputs.add(r);return r;
    }
    private EditText number(LinearLayout p,String title,String initial){
        TextView t=title==null?null:label(p,title,14,Ui.MUTED,true);
        EditText e=ui.field(initial,InputType.TYPE_CLASS_NUMBER);e.setId(View.generateViewId());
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
        values(burst,bursts,NO_BURST.equals(burstValue)&&bursts.size()>0&&!bursts.contains(NO_BURST)?"":burstValue);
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
    void editable(boolean enabled){
        editable=enabled;
        for(View v:inputs)v.setEnabled(enabled);
        scheduled.setEnabled(enabled&&model==CameraModel.YI);
        for(View v:windowInputs)v.setEnabled(enabled);
        addWindow.setEnabled(enabled&&windows.size()<DailySchedule.MAX_WINDOWS);
    }
    private void rebuildWindows(){
        windowRows.removeAllViews();windowInputs.clear();
        for(int i=0;i<windows.size();i++){
            int index=i;int[] w=windows.get(i);
            LinearLayout row=ui.row();
            Button start=ui.button(DailySchedule.time(w[0]),0,()->pickTime(index,0));
            Button end=ui.button(DailySchedule.time(w[1]),0,()->pickTime(index,1));
            start.setContentDescription("Window "+(i+1)+" start "+DailySchedule.time(w[0]));
            end.setContentDescription("Window "+(i+1)+" end "+DailySchedule.time(w[1]));
            ui.half(row,start,true);ui.half(row,end,false);
            Button remove=ui.button("−",0,()->{windows.remove(index);rebuildWindows();changed();});
            remove.setContentDescription("Remove window "+(i+1));remove.setPadding(0,0,0,0);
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
        if(windows.size()>=DailySchedule.MAX_WINDOWS)return;
        boolean[] used=new boolean[1440];
        for(int[] w:windows)if(w[0]!=w[1])for(int i=w[0];i!=w[1];i=(i+1)%1440)used[i]=true;
        int start=0;while(start<1440&&used[start])start++;
        if(start>=1440)return;
        int end=start+1;while(end<1440&&!used[end]&&end-start<60)end++;
        if(start==0&&end==1440)end=60;
        windows.add(new int[]{start,end%1440});rebuildWindows();changed();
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
        boolean daily=scheduled();AutonomousProgram.Mode mode=pattern();
        windowBox.setVisibility(daily?VISIBLE:GONE);
        groupFields.setVisibility(mode==AutonomousProgram.Mode.WINDOW?VISIBLE:GONE);
        burstFields.setVisibility(mode==AutonomousProgram.Mode.BURST?VISIBLE:GONE);
        boolean customInterval=daily||mode!=AutonomousProgram.Mode.CONTINUOUS;
        periodFields.setVisibility(customInterval?VISIBLE:GONE);
        intervalFields.setVisibility(customInterval?GONE:VISIBLE);
        periodLabel.setText(mode==AutonomousProgram.Mode.CONTINUOUS?"Take a photo every (seconds)":"Repeat group every (seconds)");
        patternNote.setText(mode==AutonomousProgram.Mode.WINDOW?"Uses native time-lapse for each group. Exact frame count needs a camera test.":
            mode==AutonomousProgram.Mode.BURST?"Uses the camera's advertised burst size.":"One photo at each interval.");
        value=null;
        try{
            DailySchedule schedule=DailySchedule.ALL_DAY;
            if(daily){
                if(windows.isEmpty())throw new IllegalArgumentException("Add at least one daily time window.");
                ArrayList<DailySchedule.Window> list=new ArrayList<>();
                for(int[] w:windows)list.add(new DailySchedule.Window(w[0],w[1]));
                schedule=new DailySchedule(list);
            }
            strip.setSchedule(schedule);
            String size=selected(resolution);if(CURRENT.equals(size))size="";
            int sec=customInterval?integer(period):millis(interval)/1000;
            String b=mode==AutonomousProgram.Mode.BURST?selected(burst):"";
            if(NO_BURST.equals(b))throw new IllegalArgumentException("Check camera to read its burst sizes.");
            int n=mode==AutonomousProgram.Mode.WINDOW?integer(count):mode==AutonomousProgram.Mode.BURST?AutonomousProgram.burstCount(b):1;
            int ms=mode==AutonomousProgram.Mode.WINDOW?millis(gap):mode==AutonomousProgram.Mode.CONTINUOUS?Math.multiplyExact(sec,1000):0;
            value=new AutonomousProgram(model,mode,n,ms,sec,size,b,schedule,"");
            error.setVisibility(GONE);
        }catch(RuntimeException e){
            if(daily)strip.setSchedule(null);
            error.setText(e instanceof NumberFormatException||e instanceof ArithmeticException?"Enter valid positive numbers.":
                e.getMessage()==null?"Check program settings.":e.getMessage());error.setVisibility(VISIBLE);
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
