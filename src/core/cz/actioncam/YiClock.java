package cz.actioncam;

import java.io.*;
import java.time.*;
import java.time.format.*;
import java.util.*;

/** Phone supplies local wall time at installation. The installed anchor
 * provides a lower bound, not a way to reconstruct elapsed off-time. */
final class YiClock {
    static final DateTimeFormatter API=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT);
    static final DateTimeFormatter FLOOR=DateTimeFormatter.ofPattern("uuuuMMddHHmmss",Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT);
    static LocalDateTime parse(String value){
        try{return LocalDateTime.parse(value,API);}catch(RuntimeException e){return null;}
    }
    static LocalDateTime photoDate(String value){
        if(value==null)return null;
        LocalDateTime parsed=parse(value.trim());
        if(parsed!=null)return parsed;
        try{return LocalDate.parse(value.trim(),DateTimeFormatter.ISO_LOCAL_DATE).atStartOfDay();}
        catch(RuntimeException e){return null;}
    }
    static String sync(YiClient client,CaptureRunner.Sink log)throws Exception{
        LocalDateTime sent=LocalDateTime.now().withNano(0);
        client.set("camera_clock",API.format(sent));
        String actual=client.command(1,"camera_clock",null).optString("param");
        LocalDateTime read=parse(actual);
        if(read==null||Math.abs(Duration.between(read,LocalDateTime.now()).getSeconds())>5)
            throw new IOException("Camera clock sync could not be verified. No daily program installed.");
        log.log("Camera clock synchronized: "+actual+" (phone local time)");
        // Use the last verified value, allowing a few seconds of boot clock
        // truncation and FAT timestamp rounding in the on-camera comparison.
        return FLOOR.format(read.minusSeconds(5));
    }
}
