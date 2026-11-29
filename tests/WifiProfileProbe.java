package cz.actioncam;
public final class WifiProfileProbe {
    static int checks;
    static void good(Runnable r){r.run();checks++;}
    static void bad(Runnable r){
        try{r.run();}catch(IllegalArgumentException e){checks++;return;}
        throw new AssertionError("Invalid input accepted");
    }
    public static void main(String[] args){
        good(()->WifiProfile.validateSsid("YDXJ_1234567"));
        good(()->WifiProfile.validateSsid("Yi kamera"));
        bad(()->WifiProfile.validateSsid(""));
        bad(()->WifiProfile.validateSsid("123456789012345678901234567890123"));
        bad(()->WifiProfile.validateSsid("x\n"));
        good(()->WifiProfile.validatePassword("12345678"));
        good(()->WifiProfile.validatePassword("camera password"));
        bad(()->WifiProfile.validatePassword("short"));
        bad(()->WifiProfile.validatePassword("1234567č"));
        System.out.println(checks+"/"+checks+" Wi-Fi profile validation cases passed");
    }
}
