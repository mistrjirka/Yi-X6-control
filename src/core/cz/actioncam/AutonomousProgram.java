package cz.actioncam;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** Immutable camera-resident program, independent of Android and the Wi-Fi session. */
public final class AutonomousProgram {
    public enum Mode { WINDOW, BURST, CONTINUOUS }
    public final CameraModel model;
    public final Mode mode;
    public final int count,gapMs,periodSeconds;
    public final String resolution,burst;
    final DailySchedule schedule;
    final String clockFloor;
    public static final String FILE="autoexec.ash", HEARTBEAT="ACTIONCAM.RUN";
    private static final String MAGIC="# ActionCameraControl autonomous v1 ";
    private static final String MAGIC2="# ActionCameraControl autonomous v2 ";
    private static final Set<Integer> LAMAX_INTERVALS=new HashSet<>(Arrays.asList(2,3,5,10,20,30,60));
    private static final Set<Integer> YI_GAPS=new HashSet<>(Arrays.asList(500,1000,2000,5000,10000,30000,60000));
    public AutonomousProgram(CameraModel model,Mode mode,int count,int gapMs,int periodSeconds,String resolution,String burst){
        this(model,mode,count,gapMs,periodSeconds,resolution,burst,DailySchedule.ALL_DAY,"");
    }
    AutonomousProgram(CameraModel model,Mode mode,int count,int gapMs,int periodSeconds,String resolution,String burst,
                      DailySchedule schedule,String clockFloor){
        this.schedule=Objects.requireNonNull(schedule);
        this.clockFloor=Objects.requireNonNull(clockFloor);
        if(!clockFloor.isEmpty())try{
            if(!clockFloor.matches("[0-9]{14}"))throw new IllegalArgumentException();
            java.time.LocalDateTime.parse(clockFloor,YiClock.FLOOR);
        }catch(RuntimeException e){throw new IllegalArgumentException("Invalid clock anchor");}
        if(schedule.scheduled()&&model!=CameraModel.YI)throw new IllegalArgumentException("Daily windows are unavailable on Lamax.");
        if(!schedule.scheduled()&&!clockFloor.isEmpty())throw new IllegalArgumentException("Unexpected clock anchor");
        if(schedule.scheduled()&&mode==Mode.CONTINUOUS&&periodSeconds<10)
            throw new IllegalArgumentException("Daily single-photo capture needs at least 10 seconds between photos.");
        this.model=Objects.requireNonNull(model);this.mode=Objects.requireNonNull(mode);
        this.count=count;this.gapMs=gapMs;this.periodSeconds=periodSeconds;
        this.resolution=resolution==null?"":resolution;this.burst=burst==null?"":burst;
        if(!this.resolution.matches("[A-Za-z0-9 .():xX/+-]{0,80}"))throw new IllegalArgumentException("Invalid resolution");
        if(periodSeconds<2||periodSeconds>86400)throw new IllegalArgumentException("Repeat period must be 2–86400 seconds");
        if(model==CameraModel.LAMAX){
            if(mode!=Mode.CONTINUOUS||count!=1||gapMs!=periodSeconds*1000||!LAMAX_INTERVALS.contains(periodSeconds))
                throw new IllegalArgumentException("Lamax supports standalone continuous time-lapse only. Choose a documented interval.");
        }else if(mode==Mode.WINDOW){
            if(count<2||count>100||!YI_GAPS.contains(gapMs))throw new IllegalArgumentException("Choose a supported native photo interval");
            long window=(long)count*gapMs;
            if(window%1000!=0||window+10000L>periodSeconds*1000L)
                throw new IllegalArgumentException("The capture window must use whole seconds and leave at least 10 seconds for saving");
        }else if(mode==Mode.BURST){
            if(burstCount(this.burst)!=count||count<2||gapMs!=0||periodSeconds<10)
                throw new IllegalArgumentException("Choose a camera-supported burst and a period of at least 10 seconds");
        }else{
            if(count!=1||gapMs!=periodSeconds*1000||(!schedule.scheduled()&&!YI_GAPS.contains(gapMs)))
                throw new IllegalArgumentException("Choose a supported continuous photo interval");
        }
    }
    public static int burstCount(String value){
        Matcher m=Pattern.compile("^(\\d+)\\s*p\\s*/\\s*(?:\\d+\\s*)?s$").matcher(value==null?"":value.trim());
        if(!m.matches())return -1;
        try{return Integer.parseInt(m.group(1));}catch(Exception e){return -1;}
    }
    public static String intervalOption(int ms,Collection<String> options){
        for(String opt:options)try{
            double value=Double.parseDouble(opt.trim().toLowerCase(Locale.ROOT).replaceAll("(?:seconds?|secs?|s)$","").trim())*1000;
            if(Math.abs(value-ms)<0.1)return opt;
        }catch(NumberFormatException ignored){}
        throw new IllegalArgumentException("Camera does not offer the requested photo interval");
    }
    public String summary(){
        String timing=java.math.BigDecimal.valueOf(gapMs,3).stripTrailingZeros().toPlainString();
        String base=mode==Mode.CONTINUOUS?"1 photo every "+periodSeconds+" s":
            mode==Mode.BURST?count+"-photo native burst every ~"+periodSeconds+" s":
            "Target "+count+" photos, "+timing+" s apart, every ~"+periodSeconds+" s";
        return base+(resolution.isEmpty()?" · current resolution":" · "+resolution);
    }
    AutonomousProgram withResolution(String size){
        return new AutonomousProgram(model,mode,count,gapMs,periodSeconds,size,burst,schedule,clockFloor);
    }
    AutonomousProgram withClockFloor(String floor){
        return new AutonomousProgram(model,mode,count,gapMs,periodSeconds,resolution,burst,schedule,floor);
    }
    private String canonical(){
        String base=model.name()+"|"+mode.name()+"|"+count+"|"+gapMs+"|"+periodSeconds+"|"+resolution+"|"+burst;
        return schedule.scheduled()?base+"|"+schedule.encode():base;
    }
    public String id(){
        try{
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(canonical().getBytes(StandardCharsets.UTF_8));
            StringBuilder id=new StringBuilder();for(int i=0;i<8;i++)id.append(String.format(Locale.ROOT,"%02x",digest[i]&255));return id.toString();
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    String runtimeId(){return schedule.scheduled()?id()+"-"+clockFloor:id();}
    public byte[] script(){
        if(model!=CameraModel.YI)throw new IllegalArgumentException("Lamax startup script support is not established");
        if(schedule.scheduled())return YiDailyScript.bundle(this).get(FILE);
        String meta=Base64.getUrlEncoder().withoutPadding().encodeToString(canonical().getBytes(StandardCharsets.UTF_8));
        String mark="lu_util exec 'echo "+id()+" > /tmp/fuse_d/"+HEARTBEAT+"; date +%s >> /tmp/fuse_d/"+HEARTBEAT+"'";
        StringBuilder text=new StringBuilder(MAGIC).append(meta).append("\n# Camera mode and resolution must match the verified boot settings.\nsleep 10\n");
        if(mode==Mode.CONTINUOUS){
            text.append("t app key shutter\n").append(mark).append("\n");
        }else{
            text.append("while true\ndo\n");
            text.append("t app key shutter\n");
            int wait=periodSeconds;
            if(mode==Mode.WINDOW){
                int duration=count*gapMs/1000;wait-=duration;
                text.append("sleep ").append(duration).append("\nt app key shutter\n");
            }
            text.append(mark).append("\nsleep ").append(wait).append("\ndone\n");
        }
        // Keep the terminating newline for the Ambarella script interpreter.
        return text.append("\n").toString().getBytes(StandardCharsets.UTF_8);
    }
    public static AutonomousProgram parse(byte[] file){
        if(file==null||file.length==0||file.length>8192)return null;
        try{
            String text=new String(file,StandardCharsets.UTF_8);
            int end=text.indexOf('\n');
            boolean daily=text.startsWith(MAGIC2);
            String magic=daily?MAGIC2:MAGIC;
            if(end<0||!text.startsWith(magic))return null;
            String value=new String(Base64.getUrlDecoder().decode(text.substring(magic.length(),end)),StandardCharsets.UTF_8);
            String[] parts=value.split("\\|",-1);
            if(parts.length!=(daily?9:7))return null;
            AutonomousProgram p=new AutonomousProgram(CameraModel.valueOf(parts[0]),Mode.valueOf(parts[1]),
                Integer.parseInt(parts[2]),Integer.parseInt(parts[3]),Integer.parseInt(parts[4]),parts[5],parts[6],
                daily?DailySchedule.parse(parts[7]):DailySchedule.ALL_DAY,daily?parts[8]:"");
            return Arrays.equals(file,p.script())?p:null;
        }catch(Exception e){return null;}
    }
    public Map<String,String> requiredSettings(Map<String,List<String>> options){
        if(model!=CameraModel.YI)throw new IllegalArgumentException("No verified Lamax setting-write protocol");
        LinkedHashMap<String,String> result=new LinkedHashMap<>();
        result.put("system_default_mode","capture");
        result.put("capture_default_mode",mode==Mode.BURST?"burst quality":
            schedule.scheduled()&&mode==Mode.CONTINUOUS?"precise quality":"precise quality cont.");
        result.put("auto_power_off","off");
        if(mode==Mode.BURST)result.put("burst_capture_number",burst);
        else if(!(schedule.scheduled()&&mode==Mode.CONTINUOUS))
            result.put("precise_cont_time",intervalOption(gapMs,options.getOrDefault("precise_cont_time",Collections.emptyList())));
        if(!resolution.isEmpty())result.put("photo_size",resolution);
        for(Map.Entry<String,String> e:result.entrySet()){
            List<String> list=options.get(e.getKey());
            if(list==null||!list.contains(e.getValue()))throw new IllegalArgumentException("Camera has not advertised "+e.getKey()+" = "+e.getValue());
        }
        return result;
    }
    Map<String,byte[]> bundle(){
        return schedule.scheduled()?YiDailyScript.bundle(this):Collections.singletonMap(FILE,script());
    }
    String dailyMetadata(){return MAGIC2+Base64.getUrlEncoder().withoutPadding()
        .encodeToString((canonical()+"|"+clockFloor).getBytes(StandardCharsets.UTF_8));}
    double photosPerDay(){return count*schedule.activeMinutes*60.0/periodSeconds;}
    /** Storage estimate, not a measured runtime. MB uses decimal units. */
    public double days(long freeBytes,double mb){
        if(freeBytes<0||!Double.isFinite(mb)||mb<=0)return Double.NaN;
        return freeBytes/(mb*1000000.0*photosPerDay());
    }
}
