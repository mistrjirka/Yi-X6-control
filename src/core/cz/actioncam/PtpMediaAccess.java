package cz.actioncam;

import java.io.*;
import java.util.*;

/** PTP object handles are not paths. Use virtual batches for bounded metadata
 * reads and preserve handle identity across the selection/download workflow. */
final class PtpMediaAccess implements MediaAccess {
    private static final int BATCH=48;
    private static final String PREFIX="000X6_";
    private final PtpIpClient client;
    private final PtpIpClient.DeviceInfo info;
    PtpMediaAccess(PtpIpClient client,PtpIpClient.DeviceInfo info){this.client=client;this.info=info;}
    private void require(int operation)throws IOException{
        if(!info.supports(operation))throw new IOException(String.format(Locale.ROOT,"Camera does not advertise media operation %04X",operation));
    }
    private static void check(CaptureRunner.Stop stop)throws InterruptedIOException{
        if(stop.stopped())throw new InterruptedIOException("Cancelled");
    }
    private List<Long> handles(CaptureRunner.Stop stop)throws IOException{
        require(PtpIpClient.GET_HANDLES);check(stop);
        TreeSet<Long> result=new TreeSet<>(Collections.reverseOrder());
        int[] values;
        try{values=client.handles(0xffffffff,0);}
        catch(PtpIpClient.Rejected e){
            require(PtpIpClient.GET_STORAGE_IDS);
            for(int id:client.storageIds()){
                check(stop);
                for(int h:client.handles(id,0))if(h!=0&&h!=-1)result.add(Integer.toUnsignedLong(h));
                if(result.size()>200000)throw new IOException("Too many camera objects");
            }
            return new ArrayList<>(result);
        }
        for(int h:values)if(h!=0&&h!=-1)result.add(Integer.toUnsignedLong(h));
        return new ArrayList<>(result);
    }
    private static String batchName(int n){return String.format(Locale.ROOT,PREFIX+"%06d",n);}
    static String label(String folder){
        if(folder!=null&&folder.matches("000X6_[0-9]{6}")){
            int n=Integer.parseInt(folder.substring(PREFIX.length()));
            return "Files "+(n*BATCH+1)+"–"+((n+1)*BATCH);
        }
        return folder;
    }
    private CameraMedia.Entry entry(String folder,long handle)throws IOException{
        require(PtpIpClient.GET_OBJECT_INFO);
        if(handle<=0||handle>=0xffffffffL)throw new IOException("Invalid media handle");
        PtpIpClient.ObjectInfo o=client.objectInfo((int)handle);
        if(o.format==0x3001||o.bytes<=0||!CameraMedia.validName(o.name)||CameraMedia.mime(o.name)==null)return null;
        return new CameraMedia.Entry(folder,o.name,o.date,o.bytes,false,handle,o.name);
    }
    @Override public List<CameraMedia.Entry> list(String folder,CaptureRunner.Stop stop)throws Exception{
        List<Long> ids=handles(stop);
        ArrayList<CameraMedia.Entry> entries=new ArrayList<>();
        if(folder.isEmpty()){
            for(int start=0;start<ids.size();start+=BATCH){
                String name=batchName(start/BATCH);
                entries.add(new CameraMedia.Entry("",name,"",-1,true,-1,
                    "Files "+(start+1)+"–"+Math.min(start+BATCH,ids.size())));
            }
            return entries;
        }
        if(!folder.matches("000X6_[0-9]{6}"))throw new IOException("Invalid media batch");
        long start=(long)Integer.parseInt(folder.substring(PREFIX.length()))*BATCH;
        if(start>=ids.size())return entries;
        for(int i=(int)start;i<Math.min(start+BATCH,ids.size());i++){
            check(stop);
            try{CameraMedia.Entry e=entry(folder,ids.get(i));if(e!=null)entries.add(e);}
            catch(PtpIpClient.Rejected e){
                // Object may have been removed during enumeration. Do not mask busy errors.
                if(e.code!=0x2009)throw e;
            }
        }
        return entries;
    }
    @Override public List<CameraMedia.Entry> candidates(String folder,long[] handles,CaptureRunner.Stop stop)throws Exception{
        ArrayList<CameraMedia.Entry> result=new ArrayList<>();
        for(long handle:handles){check(stop);CameraMedia.Entry e=entry(folder,handle);if(e!=null)result.add(e);}
        return result;
    }
    @Override public byte[] thumbnail(CameraMedia.Entry e,CaptureRunner.Stop stop)throws Exception{
        check(stop);if(!info.supports(PtpIpClient.GET_THUMB))return null;
        try{
            // Complete the bounded thumbnail transaction before releasing the
            // command session. This avoids orphaning older camera sessions.
            byte[] data=client.thumb((int)e.handle);check(stop);return data;
        }
        catch(PtpIpClient.Rejected x){
            if(x.code==0x2010||x.code==0x2005)return null;
            throw x;
        }
    }
    @Override public void copy(CameraMedia.Entry e,OutputStream out,boolean preview,CaptureRunner.Stop stop,
                               CameraMedia.Progress progress)throws Exception{
        require(PtpIpClient.GET_OBJECT);check(stop);
        client.download((int)e.handle,e.bytes,out,stop::stopped,progress);
        check(stop);
        if(!e.sameFile(entry(e.folder,e.handle)))throw new IOException("Camera file changed during transfer; not saved");
    }
    // Connection belongs to the service; do not close a second time.
    @Override public void close(){}
}
