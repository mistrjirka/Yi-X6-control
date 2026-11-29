package cz.actioncam;

import java.nio.charset.StandardCharsets;

/** Validation for an exact, WPA2 personal camera hotspot. */
public final class WifiProfile {
    private WifiProfile(){}
    public static void validateSsid(String ssid){
        if(ssid==null||ssid.trim().isEmpty()||ssid.getBytes(StandardCharsets.UTF_8).length>32||
            ssid.indexOf(0)>=0||ssid.indexOf('\n')>=0||ssid.indexOf('\r')>=0)
            throw new IllegalArgumentException("Enter the exact Wi-Fi name (1 to 32 UTF-8 bytes).");
    }
    public static void validatePassword(String password){
        if(password==null||password.length()<8||password.length()>63)
            throw new IllegalArgumentException("WPA2 password must contain 8 to 63 characters.");
        for(int i=0;i<password.length();i++){
            char c=password.charAt(i);
            if(c<32||c>126)throw new IllegalArgumentException("WPA2 password must use printable ASCII characters.");
        }
    }
}
