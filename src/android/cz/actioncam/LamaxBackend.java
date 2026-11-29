package cz.actioncam;

import android.content.Context;
import android.net.Network;
import java.io.*;
import java.net.*;
import java.util.*;

/** Experimental, read-only PTP/IP capability probe. No phone-driven schedule or vendor writes. */
final class LamaxBackend {
    static final class Result{
        final String name,source,host,battery;
        final long free;
        final int port;
        final Network network;
        Result(String name,String source,String host,int port,Network network,String battery,long free){
            this.name=name;this.source=source;this.host=host;this.port=port;this.network=network;this.battery=battery;this.free=free;
        }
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
    static Result probe(Context context,String host,int port,CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        Exception failure=null;
        for(Network network:CameraDiscovery.wifiNetworks(context)){
            if(stop.stopped())throw new InterruptedIOException("Cancelled");
            log.log("Lamax: trying PTP/IP "+host+":"+port);
            try(PtpIpClient client=PtpIpClient.connect(()->socket(network,host,port))){
                PtpIpClient.DeviceInfo info=client.deviceInfo();
                log.log("PTP identity: "+info.maker+" / "+info.model+" / "+info.version);
                log.log("PTP operations: "+hex(info.operations));
                log.log("PTP properties: "+hex(info.properties));
                Map<String,String> details=new LinkedHashMap<>();
                details.put("model",info.model);details.put("firmware",info.version);
                String battery="Not reported";
                if(info.properties.contains(0x5001)&&info.supports(PtpIpClient.GET_PROP))try{
                    int b=client.battery();if(b>=0&&b<=100)battery=b+"%";
                }catch(PtpIpClient.Rejected ignored){}
                long free=-1;
                if(info.supports(PtpIpClient.GET_STORAGE_IDS)&&info.supports(PtpIpClient.GET_STORAGE_INFO))try{
                    int[] ids=client.storageIds();
                    long total=0;free=0;int read=0;
                    for(int id:ids){
                        if(++read>8)break;
                        long[] values=client.storageInfo(id);
                        if(values[0]>=0&&values[1]>=0&&values[1]<=values[0]){
                            total=Math.addExact(total,values[0]);free=Math.addExact(free,values[1]);
                        }
                    }
                    details.put("storage_total",Long.toString(total));
                }catch(PtpIpClient.Rejected ignored){free=-1;}
                // Query standard, advertised read-only descriptors to guide a real-device driver.
                if(info.supports(PtpIpClient.GET_PROP_DESC)){
                    for(int property:new int[]{0x5003,0x5013,0x5018,0x5019,0x501A,0x501B}){
                        if(stop.stopped())throw new InterruptedIOException("Cancelled");
                        if(!info.properties.contains(property))continue;
                        try{
                            byte[] descriptor=client.data(PtpIpClient.GET_PROP_DESC,property);
                            StringBuilder bytes=new StringBuilder();
                            for(int i=0;i<Math.min(descriptor.length,256);i++)bytes.append(String.format(Locale.ROOT,"%02x",descriptor[i]&255));
                            log.log(String.format(Locale.ROOT,"PTP descriptor %04X: %s",property,bytes.toString()));
                        }catch(PtpIpClient.Rejected ignored){}
                    }
                }
                String source=network.getNetworkHandle()+"|"+host+":"+port;
                ProgramRepository.lamax(source,free,details);
                return new Result(info.model.isEmpty()?"Lamax X6 (PTP/IP)":info.model,source,host,port,network,battery,free);
            }catch(Exception e){failure=e;log.log("Lamax probe failed: "+e.getMessage());}
        }
        throw new IOException("Lamax PTP/IP not confirmed at "+host+":"+port+
            (failure==null?". Connect to its Wi-Fi first.":": "+failure.getMessage()),failure);
    }
}
