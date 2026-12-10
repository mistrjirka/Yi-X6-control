package cz.actioncam;

import java.io.*;
import java.util.*;

/** Delete only recognized DCIM media using the original Yi protocol (1281).
 * Never format, remove directories, change capture mode, or touch startup files. */
final class YiMediaDelete {
    private static final int LIMIT=20000;
    private YiMediaDelete(){}
    static void check(CaptureRunner.Stop stop)throws IOException{
        if(stop.stopped())throw new InterruptedIOException("Deletion cancelled");
    }
    static boolean empty(YiClient client,CaptureRunner.Stop stop)throws Exception{
        for(CameraMedia.Entry dir:CameraMedia.list(client,"")){
            check(stop);
            if(!CameraMedia.list(client,dir.name).isEmpty())return false;
        }
        return true;
    }
    private static void remove(YiClient client,CameraMedia.Entry e,CaptureRunner.Stop stop,CaptureRunner.Sink progress)throws Exception{
        check(stop);
        if(e.directory||e.handle!=-1||!CameraMedia.validFolder(e.folder)||e.folder.isEmpty()||
            !CameraMedia.validName(e.name)||e.mime==null)throw new IOException("Invalid camera file");
        CameraMaintenance.requireIdle(client.settings());
        check(stop);
        // Directory is confirmed by the listing in this same authenticated session.
        try{client.command(1281,null,e.name,10000);}
        catch(YiClient.Rejected rejected){throw rejected;}
        catch(Exception ex){throw new IOException("Deletion result unknown for "+e.name+". Refresh before retrying.",ex);}
        progress.log(e.key());
    }
    static void selected(YiClient client,String folder,List<CameraMedia.Entry> wanted,CaptureRunner.Stop stop,CaptureRunner.Sink progress)throws Exception{
        if(!CameraMedia.validFolder(folder)||folder.isEmpty()||wanted.isEmpty()||wanted.size()>1000)
            throw new IOException("Invalid file selection");
        check(stop);client.settings(); // discard initial connection snapshot; recheck idle for each write
        Map<String,CameraMedia.Entry> fresh=new HashMap<>();
        for(CameraMedia.Entry e:CameraMedia.list(client,folder))fresh.put(e.key(),e);
        Set<String> seen=new HashSet<>();
        for(CameraMedia.Entry e:wanted){
            if(!folder.equals(e.folder)||e.bytes<=0||e.date.isEmpty()||!e.sameFile(fresh.get(e.key()))||!seen.add(e.key()))
                throw new IOException("File selection changed. Refresh files first.");
        }
        for(CameraMedia.Entry e:wanted)remove(client,e,stop,progress);
        for(CameraMedia.Entry e:CameraMedia.list(client,folder))if(seen.contains(e.key()))
            throw new IOException("Camera still lists a deleted file. Refresh or restart camera; deletion not verified.");
    }
    static void all(YiClient client,CaptureRunner.Stop stop,CaptureRunner.Sink progress)throws Exception{
        check(stop);client.settings();
        CameraMaintenance.requireIdle(client.settings());
        Set<String> acknowledged=new HashSet<>();
        // Repeated listings handle firmware returning only a limited batch.
        for(;;){
            check(stop);boolean found=false;
            for(CameraMedia.Entry dir:CameraMedia.list(client,"")){
                check(stop);
                List<CameraMedia.Entry> batch=CameraMedia.list(client,dir.name);
                for(CameraMedia.Entry e:batch){
                    if(acknowledged.contains(e.key()))throw new IOException("Camera still lists a deleted file. Stopped without retrying.");
                    if(acknowledged.size()>=LIMIT)throw new IOException("Deletion limit reached. Refresh and check remaining files.");
                    remove(client,e,stop,progress);acknowledged.add(e.key());found=true;
                }
            }
            if(!found)return;
        }
    }
}
