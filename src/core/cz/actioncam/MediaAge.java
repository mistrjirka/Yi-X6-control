package cz.actioncam;

import java.time.*;
import java.time.format.*;
import java.time.temporal.ChronoField;
import java.util.Locale;

/** Age from the camera's timestamp, not from when the phone listed/downloaded the file. */
final class MediaAge {
    private static final DateTimeFormatter PTP=new DateTimeFormatterBuilder()
        .appendPattern("uuuuMMdd'T'HHmmss")
        .optionalStart().appendFraction(ChronoField.NANO_OF_SECOND,1,9,true).optionalEnd()
        .optionalStart().appendOffset("+HHMM","Z").optionalEnd()
        .toFormatter(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private MediaAge(){}
    static String label(String raw,Instant now,ZoneId zone){
        if(raw==null||raw.trim().isEmpty())return "Time unknown";
        String value=raw.trim();
        Instant taken;
        try{
            LocalDateTime local=YiClock.parse(value);
            if(local!=null)taken=local.atZone(zone).toInstant();
            else if(value.matches("\\d{4}-\\d{2}-\\d{2}")){
                LocalDate date=LocalDate.parse(value);
                long days=java.time.temporal.ChronoUnit.DAYS.between(date,now.atZone(zone).toLocalDate());
                if(days<0)return "Check camera clock";
                return (days==0?"Today":days==1?"Yesterday":days+" d ago")+" (date only)";
            }else{
                java.time.temporal.TemporalAccessor parsed=PTP.parse(value);
                LocalDateTime date=LocalDateTime.from(parsed);
                taken=parsed.isSupported(ChronoField.OFFSET_SECONDS)?date.toInstant(ZoneOffset.from(parsed)):date.atZone(zone).toInstant();
            }
        }catch(RuntimeException invalid){return "Time unknown";}
        long seconds=Duration.between(taken,now).getSeconds();
        if(seconds< -5)return "Check camera clock";
        if(seconds<10)return "Just now";
        if(seconds<60)return seconds+" sec ago";
        long minutes=seconds/60;
        if(minutes<60)return minutes+" min ago";
        long hours=minutes/60;
        if(hours<24)return hours+" h"+(minutes%60==0?"":" "+minutes%60+" min")+" ago";
        return hours/24+" d"+(hours%24==0?"":" "+hours%24+" h")+" ago";
    }
}
