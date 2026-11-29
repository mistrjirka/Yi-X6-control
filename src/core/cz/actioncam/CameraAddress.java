package cz.actioncam;

import java.net.*;
import java.util.*;

/** IPv4 discovery candidates from the Wi-Fi link, with no subnet scanning. */
public final class CameraAddress {
    public static final String DEFAULT_IP="192.168.42.1";
    public static final int DEFAULT_PORT=7878;
    private CameraAddress(){}
    public static long number(String address) {
        if(address==null||!address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))return -1;
        long value=0;
        for(String part:address.split("\\.")){
            int n=Integer.parseInt(part);if(n>255)return -1;value=(value<<8)|n;
        }
        return value;
    }
    public static boolean valid(String address){return number(address)>=0;}
    public static boolean sameSubnet(String a,String b,int prefix){
        long x=number(a),y=number(b);
        if(x<0||y<0||prefix<1||prefix>32)return false;
        long mask=(0xffffffffL<<(32-prefix))&0xffffffffL;
        return (x&mask)==(y&mask);
    }
    public static boolean privateAddress(String address){
        long x=number(address);if(x<0)return false;
        return sameSubnet(address,"10.0.0.0",8)||sameSubnet(address,"172.16.0.0",12)||
            sameSubnet(address,"192.168.0.0",16);
    }
    public static List<String> candidates(String local,int prefix,String dhcp,List<String> gateways,boolean internet){
        List<String> out=DiscoveryCandidates.select(local,prefix,internet,dhcp,gateways);
        out.removeIf(address->!privateAddress(address));
        return out;
    }
    public static boolean isYi(Map<String,String> settings){
        return DiscoveryCandidates.isYi(settings);
    }
}
