package cz.actioncam;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Yi DCIM file access. Control session is owned by the caller. */
public final class CameraMedia {
    public static final String ROOT="/var/www/DCIM";
    private static final Pattern FOLDER=Pattern.compile("[0-9]{3}[A-Za-z0-9_]{1,24}");
    private static final Pattern NAME=Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_. -]{0,127}");
    private static final Pattern INFO=Pattern.compile("^([0-9]+)\\s+bytes(?:\\|(.*))?$",Pattern.CASE_INSENSITIVE);
    private CameraMedia(){}
    public static boolean validFolder(String folder){return folder!=null&&(folder.isEmpty()||FOLDER.matcher(folder).matches());}
    public static boolean validName(String name){return name!=null&&NAME.matcher(name).matches()&&!name.contains("..");}
    public static String mime(String name){
        String lower=name.toLowerCase(Locale.ROOT);
        if(lower.endsWith(".jpg")||lower.endsWith(".jpeg"))return "image/jpeg";
        if(lower.endsWith(".mp4"))return "video/mp4";
        if(lower.endsWith(".mov"))return "video/quicktime";
        if(lower.endsWith(".avi"))return "video/x-msvideo";
        return null;
    }
    public static final class Entry {
        public final String folder,name,date,mime,label;
        public final long handle;
        public final long bytes;
        public final boolean directory;
        Entry(String folder,String name,String date,long bytes,boolean directory){
            this(folder,name,date,bytes,directory,-1,name);
        }
        Entry(String folder,String name,String date,long bytes,boolean directory,long handle,String label){
            this.folder=folder;this.name=name;this.date=date;this.bytes=bytes;this.directory=directory;
            this.handle=handle;this.label=label;
            this.mime=directory?null:CameraMedia.mime(name);
        }
        public String key(){return directory?name:handle>=0?"ptp:"+handle:folder+"/"+name;}
        public boolean photo(){return "image/jpeg".equals(mime);}
        public boolean sameFile(Entry e){return e!=null&&!directory&&!e.directory&&key().equals(e.key())&&name.equals(e.name)&&bytes==e.bytes&&date.equals(e.date);}
    }
    static void enter(YiClient client,String folder) throws Exception {
        if(!validFolder(folder))throw new IOException("Invalid media folder");
        String suffix="/DCIM"+(folder.isEmpty()?"":"/"+folder);
        String pwd=client.command(1283,null,"/var/www"+suffix).optString("pwd","").replaceFirst("/+$","");
        if(!pwd.equals("/var/www"+suffix)&&!pwd.equals("/tmp/fuse_d"+suffix))
            throw new IOException("Camera did not confirm the requested SD directory: "+pwd);
    }
    public static List<Entry> list(YiClient client,String folder) throws Exception {
        enter(client,folder);
        JSONArray entries=client.command(1282,null," -D -S",10000).getJSONArray("listing");
        Map<String,Entry> result=new LinkedHashMap<>();
        for(int i=0;i<entries.length();i++){
            JSONObject row=entries.getJSONObject(i);
            Iterator<String> keys=row.keys();
            while(keys.hasNext()){
                String name=keys.next(),info=row.optString(name),date="";
                long bytes=-1;
                Matcher m=INFO.matcher(info.trim());
                if(m.matches()){
                    try{bytes=Long.parseLong(m.group(1));}catch(NumberFormatException ignored){}
                    if(m.group(2)!=null)date=m.group(2).trim();
                }
                if(folder.isEmpty()){
                    String dir=name.replaceFirst("/$","");
                    if(FOLDER.matcher(dir).matches())result.put(dir,new Entry("",dir,date,-1,true));
                }else if(NAME.matcher(name).matches()&&!name.contains("..")&&mime(name)!=null){
                    result.put(name,new Entry(folder,name,date,bytes,false));
                }
            }
        }
        List<Entry> sorted=new ArrayList<>(result.values());
        // DCF names are normally sequential. Do not treat name order as a verified timestamp.
        sorted.sort((a,b)->b.name.compareToIgnoreCase(a.name));
        return Collections.unmodifiableList(sorted);
    }
    public static URL url(String host,Entry e) throws Exception {
        if(e==null||e.directory||!validFolder(e.folder)||e.folder.isEmpty()||
            !NAME.matcher(e.name).matches()||e.name.contains("..")||e.mime==null)
            throw new IOException("Invalid camera media path");
        if(host==null||!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IOException("Invalid camera IP");
        for(String p:host.split("\\."))if(Integer.parseInt(p)>255)throw new IOException("Invalid camera IP");
        return new URI("http",null,host,80,"/DCIM/"+e.folder+"/"+e.name,null,null).toURL();
    }
    public interface Progress {void update(long bytes,long total);}
    public interface Cancel {boolean cancelled();}
    /** Copy one HTTP response. Reject redirects, HTML/error bodies and incomplete files.
     * Caller owns destination cleanup. No retries after bytes have been written.
     */
    public static long copy(HttpURLConnection connection,Entry entry,OutputStream out,Cancel stop,Progress progress) throws IOException {
        connection.setInstanceFollowRedirects(false);connection.setUseCaches(false);
        connection.setRequestProperty("Cache-Control","no-cache, no-store");
        connection.setConnectTimeout(5000);connection.setReadTimeout(10000);
        connection.setRequestProperty("Accept-Encoding","identity");
        try{
            if(stop.cancelled())throw new InterruptedIOException("Transfer cancelled");
            int status=connection.getResponseCode();
            if(status!=200)throw new IOException("Camera file HTTP status "+status);
            String type=connection.getContentType();
            if(type!=null&&(type.toLowerCase(Locale.ROOT).startsWith("text/")||
                type.toLowerCase(Locale.ROOT).contains("json")))throw new IOException("Camera returned an error page instead of media");
            long declared=connection.getContentLengthLong(),expected=entry.bytes;
            if(declared>=0&&expected>=0&&declared!=expected)
                throw new IOException("Camera file size changed. Refresh files and try again.");
            long total=expected>=0?expected:declared;
            if(total<=0)throw new IOException("Camera did not report a valid file size");
            long copied=0,last=0;
            try(InputStream in=new BufferedInputStream(connection.getInputStream())){
                byte[] buffer=new byte[128*1024];
                while(true){
                    int n;
                    try{n=in.read(buffer);}
                    catch(IOException e){
                        throw new IOException("Incomplete transfer: "+copied+" of "+total+" bytes ("+e.getMessage()+")",e);
                    }
                    if(n==-1)break;
                    if(stop.cancelled())throw new InterruptedIOException("Transfer cancelled");
                    if(n==0)continue;
                    if(copied>total-n)throw new IOException("Camera sent more bytes than expected");
                    out.write(buffer,0,n);copied+=n;
                    long now=YiClient.now();
                    if(now-last>=180){progress.update(copied,total);last=now;}
                }
            }
            if(stop.cancelled())throw new InterruptedIOException("Transfer cancelled");
            if(copied!=total)throw new EOFException("Incomplete transfer: "+copied+" of "+total+" bytes");
            out.flush();progress.update(copied,total);return copied;
        }finally{connection.disconnect();}
    }
}
