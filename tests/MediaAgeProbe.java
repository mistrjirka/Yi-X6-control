package cz.actioncam;
import java.time.*;
public final class MediaAgeProbe {
    public static void main(String[] args){
        ZoneId zone=ZoneId.of("Europe/Prague");
        Instant now=Instant.parse("2026-12-10T16:30:00Z");
        String[][] cases={
            {"2026-12-10 17:30:00","Just now"},{"2026-12-10 17:29:30","30 sec ago"},
            {"2026-12-10 17:27:00","3 min ago"},{"2026-12-10 16:00:00","1 h 30 min ago"},
            {"2026-12-08 16:30:00","2 d 1 h ago"},{"2026-12-10 17:30:04","Just now"},
            {"2026-12-10 18:30:00","Check camera clock"},{"","Time unknown"},
            {"2026-02-30 17:30:00","Time unknown"},{"2026-12-10","Today (date only)"},
            {"2026-12-09","Yesterday (date only)"},{"2026-12-11","Check camera clock"},
            {"20261210T172700","3 min ago"},{"20261210T162700Z","3 min ago"},
            {"20261210T182700+0200","3 min ago"},{"20261210T172700.5","2 min ago"},
            {"date","Time unknown"},{"2026-12-10 17:30:00 garbage","Time unknown"}
        };
        for(String[] c:cases){String actual=MediaAge.label(c[0],now,zone);if(!c[1].equals(actual))throw new AssertionError(c[0]+": expected "+c[1]+", got "+actual);}
        System.out.println(cases.length+"/"+cases.length+" media age cases passed");
    }
}
