package cz.actioncam;

/** Preserve old second-based drafts when the form presents minutes. */
public final class CadenceInputProbe {
    private static int checks;
    private static void check(boolean value,String description){
        if(!value)throw new AssertionError(description);
        checks++;
    }
    private static void reject(Runnable action,String description){
        try{action.run();}catch(IllegalArgumentException expected){checks++;return;}
        throw new AssertionError(description);
    }
    public static void main(String[] args){
        check(CadenceInput.formatMinutes(60).equals("1"),"whole minute");
        check(CadenceInput.formatMinutes(300).equals("5"),"five minutes");
        check(CadenceInput.formatMinutes(30).equals("0.5"),"half minute");
        check(CadenceInput.formatMinutes(61).equals("1.016667"),"legacy 61-second field");
        check(CadenceInput.parseMinutes("5")==300,"whole minutes");
        check(CadenceInput.parseMinutes(" 0.5 ")==30,"trim whitespace");
        check(CadenceInput.parseMinutes("0,5")==30,"comma decimal");
        check(CadenceInput.parseMinutes(".5")==30,"leading decimal point");
        check(CadenceInput.parseMinutes(",5")==30,"leading decimal comma");
        check(CadenceInput.parseMinutes("1.")==60,"trailing decimal point");
        check(CadenceInput.parseMinutes("1,")==60,"trailing decimal comma");
        check(CadenceInput.parseMinutes("0.041666")==2,"round below half second");
        check(CadenceInput.parseMinutes("0.041667")==3,"round above half second");
        check(CadenceInput.parseMinutes("0.075")==5,"round exact half second up");
        check(CadenceInput.parseMinutes("1440")==86400,"maximum cadence");

        for(int seconds=2;seconds<=86400;seconds++){
            String minutes=CadenceInput.formatMinutes(seconds);
            if(CadenceInput.parseMinutes(minutes)!=seconds)
                throw new AssertionError("Changed "+seconds+" seconds via "+minutes+" minutes");
        }
        check(true,"all 86,399 valid second values round trip exactly");

        for(String invalid:new String[]{null,""," ","NaN","Infinity","-1","+1","0","0.001",
                "0.01","0.024","1440.000001","1441","1e3","1,2.3","1..2","1 2",
                "999999999999999999999999999999999999999999999999999999999999999999999"})
            reject(()->CadenceInput.parseMinutes(invalid),"accepted invalid minutes: "+invalid);
        reject(()->CadenceInput.formatMinutes(0),"zero seconds");
        reject(()->CadenceInput.formatMinutes(1),"one second");
        reject(()->CadenceInput.formatMinutes(-1),"negative seconds");
        reject(()->CadenceInput.formatMinutes(86401),"over maximum seconds");
        System.out.println(checks+"/"+checks+" cadence input cases passed (including 86,399 exact round trips)");
    }
}
