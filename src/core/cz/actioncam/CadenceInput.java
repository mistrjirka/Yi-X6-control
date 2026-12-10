package cz.actioncam;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Minute fields retain the engine's whole-second cadence, including old drafts. */
final class CadenceInput {
    private static final BigDecimal SECONDS_PER_MINUTE=BigDecimal.valueOf(60);
    private static final BigDecimal MAX_MINUTES=BigDecimal.valueOf(1440);
    private static final String RANGE="Repeat interval must be between 2 seconds and 1,440 minutes.";
    private CadenceInput(){}

    static String formatMinutes(int seconds){
        requireRange(seconds);
        return BigDecimal.valueOf(seconds).divide(SECONDS_PER_MINUTE,6,RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString();
    }

    /** Round to the nearest supported whole second. Accept either decimal separator. */
    static int parseMinutes(String text){
        String value=text==null?"":text.trim();
        if(value.length()>64||!value.matches("(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)"))
            throw new IllegalArgumentException("Enter a repeat interval in minutes, for example 5 or 0.5.");
        BigDecimal minutes=new BigDecimal(value.replace(',','.'));
        if(minutes.signum()<=0||minutes.compareTo(MAX_MINUTES)>0)
            throw new IllegalArgumentException(RANGE);
        int seconds;
        try{
            seconds=minutes.multiply(SECONDS_PER_MINUTE).setScale(0,RoundingMode.HALF_UP).intValueExact();
        }catch(ArithmeticException e){
            throw new IllegalArgumentException(RANGE);
        }
        requireRange(seconds);
        return seconds;
    }

    private static void requireRange(int seconds){
        if(seconds<2||seconds>86400)throw new IllegalArgumentException(RANGE);
    }
}
