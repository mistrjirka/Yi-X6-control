package cz.actioncam;

import java.io.*;
import java.net.*;
import java.util.*;

/** One authenticated Yi control connection, handed over to the requested operation.
 * Authentication and settings are read once, not repeated through a second TCP session.
 */
public final class VerifiedSession implements AutoCloseable, CaptureRunner.Connector {
    private final YiClient client;
    public final Map<String,String> settings;
    private boolean claimed=false;
    private VerifiedSession(YiClient client,Map<String,String> settings){
        this.client=client;this.settings=Collections.unmodifiableMap(new LinkedHashMap<>(settings));
    }
    public static boolean compatible(Map<String,String> settings,boolean strict){
        if(DiscoveryCandidates.isYi(settings))return true;
        return !strict&&settings.containsKey("capture_mode")&&settings.containsKey("system_mode")&&settings.containsKey("app_status");
    }
    public static VerifiedSession verify(Socket socket,boolean strict)throws Exception{
        YiClient client=null;
        boolean loggedIn=false;
        try{
            client=new YiClient(socket,m->{});
            client.login();loggedIn=true;
            Map<String,String> settings=client.settings();
            if(!compatible(settings,strict))throw new IOException("Unexpected camera settings");
            client.reuseSettings(settings);
            return new VerifiedSession(client,settings);
        }catch(Exception e){
            if(client!=null&&loggedIn)try{client.command(258,null,null,1000);}catch(Exception ignored){}
            try{socket.close();}catch(IOException ignored){}
            throw e;
        }
    }
    /** Read-only guard, before handing off the single authenticated session. */
    public boolean hasStartupFile(CaptureRunner.Stop stop)throws Exception{
        if(claimed)throw new IOException("Camera connection already claimed");
        return new YiProgramStore(client,()->{throw new IOException("No data socket for root check");},stop).hasStartupFile();
    }
    @Override public Socket open()throws IOException{throw new IOException("Use the existing authenticated camera connection");}
    @Override public YiClient openClient(YiClient.Listener listener)throws Exception{
        if(claimed)throw new IOException("Camera connection already claimed");
        claimed=true;client.setListener(listener);return client;
    }
    @Override public void close()throws IOException{
        if(!claimed)try{client.command(258,null,null,1000);}catch(Exception ignored){}
        client.close();
    }
}
