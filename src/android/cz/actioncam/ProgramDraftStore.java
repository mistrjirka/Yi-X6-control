package cz.actioncam;

import android.content.Context;
import android.content.SharedPreferences;

/** Saved phone-only drafts, keyed by camera model. Camera readback is never
 * written into the draft implicitly. Retains the 0.9.0 preference format. */
final class ProgramDraftStore {
    static final class Draft {
        final AutonomousProgram program;
        final double mb;
        final boolean saved;
        Draft(AutonomousProgram program,double mb,boolean saved){
            if(!Double.isFinite(mb)||mb<=0||mb>1000)throw new IllegalArgumentException("Photo size must be 0–1000 MB (greater than zero)");
            this.program=program;this.mb=mb;this.saved=saved;
        }
    }
    private final SharedPreferences drafts,legacy;
    ProgramDraftStore(Context context){
        drafts=context.getSharedPreferences("program_drafts",Context.MODE_PRIVATE);
        legacy=context.getSharedPreferences("settings",Context.MODE_PRIVATE);
    }
    private String get(CameraModel model,String key,String fallback){
        return drafts.getString(model.name()+"."+key,fallback);
    }
    DailySchedule workingHours(CameraModel model){
        if(model!=CameraModel.YI)return DailySchedule.ALL_DAY;
        String active=get(model,"daily_windows","");
        String saved=active.isEmpty()?get(model,"remembered_windows",""):active;
        try{
            DailySchedule hours=DailySchedule.parse(saved);
            if(hours.scheduled())return hours;
        }catch(IllegalArgumentException ignored){}
        return new DailySchedule(java.util.Collections.singletonList(new DailySchedule.Window(7*60,19*60)));
    }
    void rememberHours(CameraModel model,DailySchedule hours){
        if(model!=CameraModel.YI||hours==null||!hours.scheduled())return;
        String value=hours.encode();
        if(!value.equals(get(model,"remembered_windows","")))
            drafts.edit().putString(model.name()+".remembered_windows",value).apply();
    }
    Draft load(CameraModel model){
        try{
            AutonomousProgram p;
            DailySchedule schedule=model==CameraModel.YI?DailySchedule.parse(get(model,"daily_windows","")):DailySchedule.ALL_DAY;
            String size=get(model,"resolution","");
            if(model==CameraModel.LAMAX){
                int interval=Integer.parseInt(get(model,"interval","20"));
                p=new AutonomousProgram(model,AutonomousProgram.Mode.CONTINUOUS,1,interval*1000,interval,size,"");
            }else{
                int period=Integer.parseInt(get(model,"period",legacy.getString("period","60")));
                String mode=get(model,"mode","Timed group (experimental)");
                if(mode.equals("Native burst")){
                    String burst=get(model,"burst","");
                    p=new AutonomousProgram(model,AutonomousProgram.Mode.BURST,AutonomousProgram.burstCount(burst),0,period,size,burst,schedule,"");
                }else if(mode.equals("Continuous time-lapse")){
                    p=new AutonomousProgram(model,AutonomousProgram.Mode.CONTINUOUS,1,Math.multiplyExact(period,1000),period,size,"",schedule,"");
                }else{
                    int count=Integer.parseInt(get(model,"count",legacy.getString("count","4")));
                    String oldGap=java.math.BigDecimal.valueOf(Integer.parseInt(legacy.getString("gap","500")),3).stripTrailingZeros().toPlainString();
                    int gap=new java.math.BigDecimal(get(model,"gap",oldGap)).multiply(java.math.BigDecimal.valueOf(1000)).intValueExact();
                    p=new AutonomousProgram(model,AutonomousProgram.Mode.WINDOW,count,gap,period,size,"",schedule,"");
                }
            }
            double mb=Double.parseDouble(get(model,"mb","2.8"));
            return new Draft(p,mb,(p.id()+":"+mb).equals(get(model,"signature","")));
        }catch(RuntimeException e){
            AutonomousProgram p=model==CameraModel.LAMAX?
                new AutonomousProgram(model,AutonomousProgram.Mode.CONTINUOUS,1,20000,20,"",""):
                new AutonomousProgram(model,AutonomousProgram.Mode.WINDOW,4,500,60,"","");
            return new Draft(p,2.8,false);
        }
    }
    Draft save(AutonomousProgram p,double mb){
        // Keep the last working hours when the active draft becomes all-day.
        rememberHours(p.model,p.schedule);
        Draft result=new Draft(p,mb,true);
        String k=p.model.name()+".";
        SharedPreferences.Editor e=drafts.edit().putString(k+"resolution",p.resolution).putString(k+"burst",p.burst)
            .putString(k+"period",Integer.toString(p.periodSeconds)).putString(k+"mode",ProgramOverview.pattern(p))
            .putString(k+"mb",Double.toString(mb)).putString(k+"signature",p.id()+":"+mb)
            .putString(k+"daily_windows",p.schedule.encode());
        if(p.model==CameraModel.LAMAX)e.putString(k+"interval",Integer.toString(p.periodSeconds));
        else if(p.mode==AutonomousProgram.Mode.WINDOW)e.putString(k+"count",Integer.toString(p.count))
            .putString(k+"gap",java.math.BigDecimal.valueOf(p.gapMs,3).stripTrailingZeros().toPlainString());
        e.apply();return result;
    }
}
