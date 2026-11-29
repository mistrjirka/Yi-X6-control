package cz.actioncam;

import java.util.*;

/** Select only directly attached IPv4 endpoints; never scan a subnet. */
public final class DiscoveryCandidates {
    public static final String DEFAULT_YI="192.168.42.1";
    public static final int PORT=7878;
    private DiscoveryCandidates(){}
    static long ipv4(String address){
        if(address==null||!address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))return -1;
        long value=0;
        for(String part:address.split("\\.")){
            int n=Integer.parseInt(part);if(n>255)return -1;
            value=(value<<8)|n;
        }
        return value;
    }
    public static boolean onLink(String candidate,String local,int prefix){
        long a=ipv4(candidate),b=ipv4(local);
        if(a<=0||b<=0||prefix<1||prefix>32||a==b)return false;
        long mask=(0xffffffffL<<(32-prefix))&0xffffffffL;
        if((a&mask)!=(b&mask))return false;
        // Reject subnet and broadcast addresses on ordinary LANs.
        if(prefix<31&&((a&~mask)==0||(a&~mask)==(0xffffffffL&~mask)))return false;
        int first=(int)(a>>>24);
        return first>0&&first!=127&&first<224;
    }
    public static List<String> select(String local,int prefix,boolean validated,String dhcp,List<String> gateways){
        Set<String> result=new LinkedHashSet<>();
        if(onLink(DEFAULT_YI,local,prefix))result.add(DEFAULT_YI);
        // A custom direct-camera hotspot normally has no Internet validation.
        // On regular Internet Wi-Fi, do not probe unrelated routers.
        if(!validated||!result.isEmpty()){
            if(onLink(dhcp,local,prefix))result.add(dhcp);
            for(String gateway:gateways)if(onLink(gateway,local,prefix))result.add(gateway);
        }
        return new ArrayList<>(result);
    }
    public static boolean isYi(Map<String,String> settings){
        String hw=settings.getOrDefault("hw_version","").toUpperCase(Locale.ROOT);
        String sw=settings.getOrDefault("sw_version","").toUpperCase(Locale.ROOT);
        return (hw.startsWith("YDXJ")||sw.startsWith("YDXJ"))
            &&settings.containsKey("capture_mode")&&settings.containsKey("app_status");
    }
}
