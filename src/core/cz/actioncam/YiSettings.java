package cz.actioncam;

import org.json.*;
import java.io.*;
import java.util.*;

/** Firmware-advertised values only. Never guess a resolution or sound setting. */
public final class YiSettings {
    private YiSettings(){}
    public static final List<String> KEYS=Collections.unmodifiableList(Arrays.asList(
        "photo_size","precise_cont_time","burst_capture_number","system_default_mode","capture_default_mode",
        "auto_power_off","buzzer_volume","led_mode","photo_quality","photo_stamp"));
    public static Map<String,List<String>> readOptions(YiClient client,Map<String,String> actual)throws Exception{
        Map<String,List<String>> result=new LinkedHashMap<>();
        for(String key:KEYS){
            if(!actual.containsKey(key))continue;
            List<String> values=new ArrayList<>();
            try{
                JSONObject reply=client.command(9,null,key);
                if(reply.has("permission")&&!"settable".equals(reply.optString("permission")))continue;
                JSONArray options=reply.getJSONArray("options");
                for(int i=0;i<options.length()&&i<64;i++)values.add(options.getString(i));
            }catch(YiClient.Rejected|JSONException e){
                values.clear();
                // Older original Yi firmware exposes the choices via msg 3.
                try{
                    JSONArray a=client.command(3,null,key).getJSONArray("param");
                    String text=a.getJSONObject(0).optString(key);
                    if(text.startsWith("settable:"))
                        for(String value:text.substring(9).split("#"))if(!value.isEmpty())values.add(value);
                }catch(YiClient.Rejected|JSONException ignored){}
            }
            if(!values.isEmpty())result.put(key,Collections.unmodifiableList(values));
        }
        return Collections.unmodifiableMap(result);
    }
    public static Map<String,String> setVerified(YiClient client,String key,String value,Map<String,List<String>> options)throws Exception{
        if(!KEYS.contains(key)||!options.getOrDefault(key,Collections.emptyList()).contains(value))
            throw new IOException("Camera did not advertise this setting");
        client.set(key,value);
        Map<String,String> actual=client.settings();
        if(!value.equals(actual.get(key)))throw new IOException("Setting readback disagrees for "+key);
        return actual;
    }
}
