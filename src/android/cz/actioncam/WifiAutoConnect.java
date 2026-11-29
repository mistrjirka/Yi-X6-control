package cz.actioncam;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import android.security.keystore.*;
import android.util.Base64;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Owns one opt-in local-only Wi-Fi request for the entire app process.
 * No location scanning, no global network binding, no password in logs.
 */
final class WifiAutoConnect implements Application.ActivityLifecycleCallbacks {
    private static final String KEY="actioncam_wifi_credentials_v1";
    private static WifiAutoConnect instance;
    private final Context app;
    private final SharedPreferences prefs;
    private final ConnectivityManager manager;
    private final Handler main=new Handler(Looper.getMainLooper());
    private ConnectivityManager.NetworkCallback request;
    private volatile Network network;
    private volatile boolean connecting;
    private volatile String status="";
    private int started;
    private final Runnable idleRelease=()->releaseIfIdle();
    private WifiAutoConnect(Context context){
        app=context.getApplicationContext();
        prefs=app.getSharedPreferences("camera_wifi",Context.MODE_PRIVATE);
        manager=app.getSystemService(ConnectivityManager.class);
        ((Application)app).registerActivityLifecycleCallbacks(this);
    }
    static synchronized WifiAutoConnect get(Context c){
        if(instance==null)instance=new WifiAutoConnect(c);
        return instance;
    }
    static Network preferredNetwork(){
        WifiAutoConnect w=instance;return w==null?null:w.network;
    }
    static void serviceFinished(){
        WifiAutoConnect w=instance;if(w!=null)w.main.post(()->w.scheduleRelease());
    }
    String ssid(){return prefs.getString("ssid","");}
    boolean configured(){return !ssid().isEmpty()&&prefs.contains("ciphertext")&&prefs.contains("iv");}
    boolean enabled(){return configured()&&prefs.getBoolean("auto_join",false);}
    boolean connecting(){return connecting;}
    boolean connected(){return network!=null;}
    String status(){return status;}
    static boolean supported(){return Build.VERSION.SDK_INT>=29;}
    static String permission(){
        return Build.VERSION.SDK_INT>=33?Manifest.permission.NEARBY_WIFI_DEVICES:Manifest.permission.ACCESS_FINE_LOCATION;
    }
    boolean permitted(){return app.checkSelfPermission(permission())==PackageManager.PERMISSION_GRANTED;}
    private javax.crypto.SecretKey key(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        java.security.Key existing=store.getKey(KEY,null);
        if(existing instanceof javax.crypto.SecretKey)return (javax.crypto.SecretKey)existing;
        if(!create)throw new IOException("Saved Wi-Fi password is no longer available. Set it up again.");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return generator.generateKey();
    }
    private String password()throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,
            Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP)));
        cipher.updateAAD(ssid().getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.decode(prefs.getString("ciphertext",""),Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    void configure(String ssid,String password,boolean enabled)throws Exception{
        WifiProfile.validateSsid(ssid);
        if(password.isEmpty()&&configured()&&ssid.equals(ssid())){
            prefs.edit().putBoolean("auto_join",enabled).apply();return;
        }
        WifiProfile.validatePassword(password);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key(true));
        cipher.updateAAD(ssid.getBytes(StandardCharsets.UTF_8));
        byte[] encrypted=cipher.doFinal(password.getBytes(StandardCharsets.UTF_8));
        release();
        prefs.edit().putString("ssid",ssid).putBoolean("auto_join",enabled)
            .putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
            .putString("ciphertext",Base64.encodeToString(encrypted,Base64.NO_WRAP)).apply();
        status="Wi-Fi saved";
    }
    void forget()throws Exception{
        release();prefs.edit().clear().apply();
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);store.deleteEntry(KEY);
        status="";
    }
    /** Called only by a visible Activity; no permission prompts or retries from background. */
    void connect(){
        if(!supported()){status="Use Android Wi-Fi settings on this phone";return;}
        if(!configured()){status="Set up your camera Wi-Fi first";return;}
        if(!permitted()){status="Allow nearby Wi-Fi access to connect";return;}
        if(connecting||connected())return;
        WifiManager wifi=app.getSystemService(WifiManager.class);
        if(wifi==null||!wifi.isWifiEnabled()){status="Turn on Wi-Fi in Android settings";return;}
        try{
            WifiNetworkSpecifier specifier=new WifiNetworkSpecifier.Builder().setSsid(ssid())
                .setWpa2Passphrase(password()).build();
            NetworkRequest req=new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(specifier).build();
            final ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
                @Override public void onAvailable(Network n){main.post(()->{
                    if(request!=this)return;
                    connecting=false;network=n;status="Camera Wi-Fi connected";
                    scheduleRelease();
                });}
                @Override public void onUnavailable(){main.post(()->{
                    if(request!=this)return;
                    release();status="Hotspot unavailable or connection not approved";
                });}
                @Override public void onLost(Network n){main.post(()->{
                    if(request!=this)return;
                    if(n.equals(network)||network==null){
                        release();status="Camera Wi-Fi disconnected";
                    }
                });}
            };
            request=callback;connecting=true;status="Connecting to "+ssid()+"...";
            main.removeCallbacks(idleRelease);
            try{manager.requestNetwork(req,callback,30000);}
            catch(Exception e){release();status="Android could not request camera Wi-Fi. Check permission and Wi-Fi settings.";}
        }catch(Exception e){
            status="Cannot use saved Wi-Fi details. Edit the hotspot setup.";
        }
    }
    void cancel(){release();status="Wi-Fi request cancelled";}
    private void release(){
        main.removeCallbacks(idleRelease);
        ConnectivityManager.NetworkCallback old=request;request=null;network=null;connecting=false;
        if(old!=null)try{manager.unregisterNetworkCallback(old);}catch(RuntimeException ignored){}
    }
    private void scheduleRelease(){
        main.removeCallbacks(idleRelease);
        if(started==0&&!connecting&&!CaptureService.running&&request!=null)
            main.postDelayed(idleRelease,2000);
    }
    private void releaseIfIdle(){
        if(started==0&&!connecting&&!CaptureService.running){release();status="Camera Wi-Fi released";}
    }
    @Override public void onActivityStarted(Activity a){started++;main.removeCallbacks(idleRelease);}
    @Override public void onActivityStopped(Activity a){started=Math.max(0,started-1);scheduleRelease();}
    @Override public void onActivityCreated(Activity a,Bundle b){}
    @Override public void onActivityResumed(Activity a){}
    @Override public void onActivityPaused(Activity a){}
    @Override public void onActivitySaveInstanceState(Activity a,Bundle b){}
    @Override public void onActivityDestroyed(Activity a){}
}
