package cz.actioncam;
import java.util.*;
public final class DiscoveryProbe {
    static void check(Object actual,Object expected){
        if(!Objects.equals(actual,expected))throw new AssertionError(actual+" != "+expected);
    }
    public static void main(String[] args){
        check(DiscoveryCandidates.select("192.168.42.2",24,false,"192.168.42.1",Arrays.asList("192.168.42.1")),Arrays.asList("192.168.42.1"));
        check(DiscoveryCandidates.select("192.168.42.2",24,true,null,Collections.emptyList()),Arrays.asList("192.168.42.1"));
        check(DiscoveryCandidates.select("192.168.50.172",24,true,"192.168.50.1",Arrays.asList("192.168.50.1")),Collections.emptyList());
        check(DiscoveryCandidates.select("10.7.0.4",24,false,"10.7.0.1",Arrays.asList("10.7.0.1","10.7.0.255","192.168.42.1","10.7.0.4","10.7.0.0")),Arrays.asList("10.7.0.1"));
        check(DiscoveryCandidates.select("10.7.0.4",24,false,"10.7.0.2",Arrays.asList("10.7.0.1")),Arrays.asList("10.7.0.2","10.7.0.1"));
        check(DiscoveryCandidates.select("192.168.42.130",25,true,"192.168.42.129",Arrays.asList("192.168.42.129")),Collections.emptyList());
        Map<String,String> yi=new HashMap<>();
        yi.put("hw_version","YDXJ_v26L");yi.put("sw_version","YDXJv26L_1.5.6");
        yi.put("capture_mode","precise quality");yi.put("app_status","idle");
        check(DiscoveryCandidates.isYi(yi),true);
        yi.remove("hw_version");check(DiscoveryCandidates.isYi(yi),true);
        yi.put("sw_version","router");check(DiscoveryCandidates.isYi(yi),false);
        yi.put("sw_version","YDXJv26L_1.5.6");yi.remove("capture_mode");check(DiscoveryCandidates.isYi(yi),false);
        System.out.println("10/10 discovery cases passed");
    }
}
