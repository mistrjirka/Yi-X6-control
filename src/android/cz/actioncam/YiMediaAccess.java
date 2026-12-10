package cz.actioncam;

import android.net.Network;
import java.io.*;
import java.net.*;
import java.util.*;

/** Preserve the Yi's original idle file-server flow. During an autonomous
 * program (or an already busy camera), use read-only listing and an existing
 * HTTP server only. Never toggle the viewfinder or stop capture to browse. */
final class YiMediaAccess implements MediaAccess {
    private final YiClient client;
    private final Network network;
    private final String host;
    private final boolean protectedProgram;
    private final CaptureRunner.Sink log;
    private boolean webStarted,changedPreview;
    YiMediaAccess(CaptureRunner.Connector connector,Network network,String host,boolean protectedProgram,CaptureRunner.Sink log)throws Exception{
        this.client=connector.openClient(m->{});this.network=network;this.host=host;
        this.protectedProgram=protectedProgram;this.log=log;
        try{client.login();}catch(Exception e){client.close();throw e;}
    }
    @Override public List<CameraMedia.Entry> list(String folder,CaptureRunner.Stop stop)throws Exception{
        if(stop.stopped())throw new InterruptedIOException("Cancelled");
        return CameraMedia.list(client,folder);
    }
    @Override public List<CameraMedia.Entry> candidates(String folder,long[] handles,CaptureRunner.Stop stop)throws Exception{
        for(long handle:handles)if(handle!=-1)throw new IOException("Wrong camera media identity");
        return list(folder,stop);
    }
    @Override public void delete(String folder,List<CameraMedia.Entry> selected,boolean all,CaptureRunner.Stop stop,CaptureRunner.Sink progress)throws Exception{
        if(all)YiMediaDelete.all(client,stop,progress);
        else YiMediaDelete.selected(client,folder,selected,stop,progress);
    }
    @Override public void prepare(boolean thumbnails,CaptureRunner.Stop stop)throws Exception{
        if(stop.stopped())throw new InterruptedIOException("Cancelled");
        if(network==null)throw new IOException("Camera Wi-Fi is not available");
        if(protectedProgram)return;
        Map<String,String> settings=client.settings();
        try{CameraMaintenance.requireIdle(settings);}
        catch(IOException e){return;} // Read-only access is permitted while busy.
        if("off".equals(settings.get("preview_status"))){
            changedPreview=true;client.set("preview_status","on");
        }
        webStarted=true;client.command(259,null,"none_force",thumbnails?3000:10000);
    }
    private HttpURLConnection http(CameraMedia.Entry entry)throws Exception{
        return (HttpURLConnection)network.openConnection(CameraMedia.url(host,entry));
    }
    @Override public byte[] thumbnail(CameraMedia.Entry e,CaptureRunner.Stop stop)throws Exception{
        return JpegThumbnail.extract(PhotoHttp.prefix(http(e),96*1024,stop::stopped));
    }
    @Override public void copy(CameraMedia.Entry e,OutputStream out,boolean preview,CaptureRunner.Stop stop,
                               CameraMedia.Progress progress)throws Exception{
        if(preview)PhotoHttp.transfer(http(e),e.bytes,out,stop::stopped,progress::update);
        else CameraMedia.copy(http(e),e,out,stop::stopped,progress);
    }
    @Override public void close()throws IOException{
        if(webStarted)try{client.command(260,null,null);}catch(Exception e){log.log("File server close: "+e.getMessage());}
        if(changedPreview)try{client.set("preview_status","off");}catch(Exception e){log.log("File server setting restore: "+e.getMessage());}
        try{client.command(258,null,null);}catch(Exception ignored){}
        client.close();
    }
}
