package cz.actioncam;

import java.util.*;

/** A daily schedule of non-overlapping local-time windows. Empty = all day.
 * End is exclusive. Overnight windows continue across midnight. */
final class DailySchedule {
    static final DailySchedule ALL_DAY=new DailySchedule(Collections.emptyList());
    static final int MAX_WINDOWS=6;
    static final class Window {
        final int start,end;
        Window(int start,int end){
            if(start<0||start>=1440||end<0||end>=1440||start==end)
                throw new IllegalArgumentException("Start and end must be different valid times.");
            this.start=start;this.end=end;
        }
        boolean contains(int minute){return start<end?minute>=start&&minute<end:minute>=start||minute<end;}
        int minutes(){return (end-start+1440)%1440;}
        String label(){return time(start)+"–"+time(end);}
    }
    final List<Window> windows;
    final int activeMinutes;
    DailySchedule(List<Window> windows){
        if(windows.size()>MAX_WINDOWS)throw new IllegalArgumentException("Use at most "+MAX_WINDOWS+" daily windows.");
        List<Window> sorted=new ArrayList<>(windows);
        sorted.sort(Comparator.comparingInt(w->w.start));
        boolean[] used=new boolean[1440];
        int total=0;
        for(Window w:sorted)for(int m=0;m<1440;m++)if(w.contains(m)){
            if(used[m])throw new IllegalArgumentException("Daily windows overlap.");
            used[m]=true;total++;
        }
        this.windows=Collections.unmodifiableList(sorted);
        activeMinutes=sorted.isEmpty()?1440:total;
    }
    boolean scheduled(){return !windows.isEmpty();}
    boolean active(int minute){
        if(!scheduled())return true;
        for(Window w:windows)if(w.contains(minute))return true;
        return false;
    }
    static String time(int minute){return String.format(Locale.ROOT,"%02d:%02d",minute/60,minute%60);}
    static int hhmm(int minute){return minute/60*100+minute%60;}
    String encode(){
        StringJoiner j=new StringJoiner(",");
        for(Window w:windows)j.add(w.start+"-"+w.end);
        return j.toString();
    }
    static DailySchedule parse(String raw){
        if(raw==null||raw.isEmpty())return ALL_DAY;
        List<Window> list=new ArrayList<>();
        if(raw.length()>100)throw new IllegalArgumentException("Invalid daily schedule");
        for(String s:raw.split(",",-1)){
            if(!s.matches("[0-9]{1,4}-[0-9]{1,4}"))throw new IllegalArgumentException("Invalid daily window");
            String[] p=s.split("-");
            list.add(new Window(Integer.parseInt(p[0]),Integer.parseInt(p[1])));
        }
        return new DailySchedule(list);
    }
    String label(){
        if(!scheduled())return "Continuous · 24 hours/day";
        StringJoiner j=new StringJoiner(", ");
        for(Window w:windows)j.add(w.label());
        return "Every day "+j;
    }
}
