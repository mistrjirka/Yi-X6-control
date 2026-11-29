package cz.actioncam;

import android.content.Context;
import android.net.Network;
import java.io.*;
import java.net.*;
import java.util.*;

/** Android network binding and status readback for the independent PTP driver.
 * The service owns exactly one connection. No SDK or phone-side capture loop. */
final class LamaxBackend {
    static boolean accepts(String action){return "LAMAX_START".equals(action)||"LAMAX_STOP".equals(action);}
    static final class Connection implements AutoCloseable {
        final String name,source,host;
        final int port;
        final Network network;
        final PtpIpClient client;
        final PtpIpClient.DeviceInfo info;
        final LamaxCamera camera;
        Connection(String host,int port,Network network,PtpIpClient client,PtpIpClient.DeviceInfo info){
            this.host=host;this.port=port;this.network=network;this.client=client;this.info=info;
            name=info.model.isEmpty()?"Lamax X6 (PTP/IP)":info.model;
            // Bind catalog selections to the actual camera, not just its default IP.
            String identity=info.maker+"|"+info.model+"|"+info.version+"|"+info.serial;
            source=network.getNetworkHandle()+"|"+host+":"+port+"|"+identity;
            camera=new LamaxCamera(client,info);
        }
        MediaAccess media(){return new PtpMediaAccess(client,info);}
        @Override public void close(){client.close();}
    }
    static final class Status {
        final String battery;
        final long free;
        Status(String battery,long free){this.battery=battery;this.free=free;}
    }
    private static Socket socket(Network n,String host,int port)throws IOException{
        Socket s=n.getSocketFactory().createSocket();
        try{s.connect(new InetSocketAddress(host,port),3000);return s;}
        catch(IOException e){try{s.close();}catch(IOException ignored){}throw e;}
    }
    private static String hex(Set<Integer> values){
        List<String> s=new ArrayList<>();for(int n:values)s.add(String.format(Locale.ROOT,"0x%04X",n));
        return String.join(", ",s);
    }
    static Connection connect(Context context,String host,int port,CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        Exception failure=null;
        if(!CameraAddress.valid(host)||port<1||port>65535)throw new IOException("Invalid camera address");
        for(Network network:CameraDiscovery.wifiNetworks(context)){
            if(stop.stopped())throw new InterruptedIOException("Cancelled");
            log.log("Lamax: trying PTP/IP "+host+":"+port);
            PtpIpClient client=null;
            try{
                client=PtpIpClient.connect(()->socket(network,host,port));
                PtpIpClient.DeviceInfo info=client.deviceInfo();
                if(info.model.isEmpty()&&info.maker.isEmpty())throw new IOException("PTP camera identity not reported");
                if(stop.stopped())throw new InterruptedIOException("Cancelled");
                log.log("PTP identity: "+info.maker+" / "+info.model+" / "+info.version);
                log.log("PTP operations: "+hex(info.operations));log.log("PTP properties: "+hex(info.properties));
                return new Connection(host,port,network,client,info);
            }catch(Exception e){
                if(client!=null)client.close();failure=e;log.log("Lamax connection failed: "+e.getMessage());
            }
        }
        throw new IOException("Cannot connect to Lamax PTP/IP at "+host+":"+port+
            (failure==null?". Connect to its Wi-Fi first.":": "+failure.getMessage()),failure);
    }
    static Status read(Connection c,CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        if(stop.stopped())throw new InterruptedIOException("Cancelled");
        LamaxCamera.State state=c.camera.read();
        Map<String,String> actual=new LinkedHashMap<>();
        actual.put("model",c.info.model);actual.put("firmware",c.info.version);
        String battery="Not reported";
        if(c.info.properties.contains(0x5001)&&c.info.supports(PtpIpClient.GET_PROP))try{
            int b=c.client.battery();if(b>=0&&b<=100)battery=b+"%";
        }catch(PtpIpClient.Rejected ignored){}
        long free=-1;
        if(c.info.supports(PtpIpClient.GET_STORAGE_IDS)&&c.info.supports(PtpIpClient.GET_STORAGE_INFO))try{
            int[] ids=c.client.storageIds();
            long total=0,available=0;boolean valid=ids.length>0&&ids.length<=8;
            for(int i=0;i<Math.min(8,ids.length);i++){
                if(stop.stopped())throw new InterruptedIOException("Cancelled");
                long[] values=c.client.storageInfo(ids[i]);
                if(values[0]<0||values[1]<0||values[1]>values[0]){valid=false;break;}
                total=Math.addExact(total,values[0]);available=Math.addExact(available,values[1]);
            }
            if(valid){free=available;actual.put("storage_total",Long.toString(total));}
        }catch(PtpIpClient.Rejected|ArithmeticException ignored){}
        long photos=-1;
        if(state.running())try{photos=c.camera.jpegHandles().size();}
        catch(PtpIpClient.Rejected ignored){}
        ProgramRepository.lamax(c.source,free,actual,state,photos);
        log.log("Lamax reported mode "+state.mode+", interval "+state.interval+", duration "+state.duration);
        return new Status(battery,free);
    }
}
