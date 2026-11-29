package cz.actioncam;

import android.content.Context;
import android.net.*;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.util.*;

/** Try the known Yi address directly on every available Wi-Fi network.
 * Gateway/DHCP candidates are fallbacks only. No prerequisite subnet or Internet check.
 */
final class CameraDiscovery {
    static final class Endpoint {
        final Network network;final String host;final int port;
        Endpoint(Network n,String h,int p){network=n;host=h;port=p;}
        Socket connect(int timeout)throws IOException{
            Socket socket=network.getSocketFactory().createSocket();
            try{socket.connect(new InetSocketAddress(host,port),timeout);return socket;}
            catch(IOException e){try{socket.close();}catch(IOException ignored){}throw e;}
        }
        String source(){return network.getNetworkHandle()+"|"+host+":"+port;}
    }
    static final class Connection implements AutoCloseable {
        final Endpoint endpoint;final VerifiedSession session;
        Connection(Endpoint endpoint,VerifiedSession session){this.endpoint=endpoint;this.session=session;}
        @Override public void close()throws IOException{session.close();}
    }
    private CameraDiscovery(){}
    static List<Network> wifiNetworks(Context context){
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        LinkedHashSet<Network> networks=new LinkedHashSet<>();
        Network preferred=WifiAutoConnect.preferredNetwork();
        if(preferred!=null)networks.add(preferred);
        Network active=manager.getActiveNetwork();
        if(active!=null){
            NetworkCapabilities caps=manager.getNetworkCapabilities(active);
            if(caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))networks.add(active);
        }
        for(Network network:manager.getAllNetworks()){
            NetworkCapabilities caps=manager.getNetworkCapabilities(network);
            if(caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))networks.add(network);
        }
        return new ArrayList<>(networks);
    }
    private static List<Endpoint> endpoints(Context context,boolean automatic,String host,int port){
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        List<Network> networks=wifiNetworks(context);
        List<Endpoint> result=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        // Crucial: direct address first, even with missing or unusual link metadata.
        for(Network network:networks){
            Endpoint e=new Endpoint(network,automatic?CameraAddress.DEFAULT_IP:host,automatic?CameraAddress.DEFAULT_PORT:port);
            if(CameraAddress.valid(e.host)&&seen.add(e.source()))result.add(e);
        }
        if(!automatic)return result;
        for(Network network:networks){
            LinkProperties props=manager.getLinkProperties(network);
            if(props==null)continue;
            List<String> gateways=new ArrayList<>();
            for(RouteInfo route:props.getRoutes())
                if(route.isDefaultRoute()&&route.getGateway() instanceof Inet4Address)
                    gateways.add(route.getGateway().getHostAddress());
            String dhcp=null;
            if(Build.VERSION.SDK_INT>=30&&props.getDhcpServerAddress()!=null)dhcp=props.getDhcpServerAddress().getHostAddress();
            NetworkCapabilities caps=manager.getNetworkCapabilities(network);
            boolean internet=caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            for(LinkAddress address:props.getLinkAddresses()){
                if(!(address.getAddress() instanceof Inet4Address))continue;
                for(String candidate:CameraAddress.candidates(address.getAddress().getHostAddress(),address.getPrefixLength(),dhcp,gateways,internet)){
                    Endpoint e=new Endpoint(network,candidate,CameraAddress.DEFAULT_PORT);
                    if(seen.add(e.source()))result.add(e);
                }
            }
        }
        return result;
    }
    static String key(Context context){
        List<String> keys=new ArrayList<>();
        for(Network network:wifiNetworks(context))keys.add(Long.toString(network.getNetworkHandle()));
        Collections.sort(keys);return android.text.TextUtils.join(";",keys);
    }
    static void invalidate(){} // Every operation checks a fresh authenticated connection.
    static Connection resolve(Context context,boolean automatic,String manualHost,int manualPort,
                              CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        List<Endpoint> list=endpoints(context,automatic,manualHost,manualPort);
        if(list.isEmpty())throw new IOException("No accessible Wi-Fi network. Join the Yi hotspot in Android Wi-Fi settings.");
        String firstFailure=null,lastFailure=null;
        int tried=0;
        for(Endpoint e:list){
            if(stop.stopped())throw new InterruptedIOException("Cancelled");
            if(++tried>8)break;
            log.log("Trying "+e.host+":"+e.port+" via Wi-Fi "+e.network.getNetworkHandle());
            try{
                VerifiedSession session=VerifiedSession.verify(e.connect(3000),
                    automatic&&!CameraAddress.DEFAULT_IP.equals(e.host));
                if(stop.stopped()){session.close();throw new InterruptedIOException("Cancelled");}
                return new Connection(e,session);
            }catch(Exception ex){
                String reason=ex.getMessage()==null?ex.getClass().getSimpleName():ex.getMessage();
                log.log("Connection attempt failed: "+e.host+" ("+reason+")");
                if(firstFailure==null)firstFailure=reason;
                lastFailure=reason;
            }
        }
        throw new IOException("Cannot connect to "+(automatic?CameraAddress.DEFAULT_IP:manualHost)+":"+
            (automatic?CameraAddress.DEFAULT_PORT:manualPort)+". "+firstFailure);
    }
}
