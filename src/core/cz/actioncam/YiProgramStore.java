package cz.actioncam;

import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** Restricted SD-root program transfer. Existing unknown scripts are never overwritten.
 * Installation is not boot/execution verification.
 */
public final class YiProgramStore {
    public interface DataSocket {Socket open()throws Exception;}
    public static final String ROOT="/tmp/fuse_d";
    private static final int LIMIT=8192;
    private static final Pattern SIZE=Pattern.compile("^(\\d+)\\s+bytes(?:\\|.*)?$");
    private final YiClient client;
    private final DataSocket data;
    private final CaptureRunner.Stop stop;
    public YiProgramStore(YiClient client,DataSocket data,CaptureRunner.Stop stop){this.client=client;this.data=data;this.stop=stop;}
    public static final class Inspection{
        public final boolean present;
        public final AutonomousProgram program;
        public final String checkpoint;
        public final boolean settingsMatch;
        public final String scheduleStatus;
        Inspection(boolean present,AutonomousProgram program,String checkpoint,boolean settingsMatch){
            this(present,program,checkpoint,settingsMatch,"");
        }
        Inspection(boolean present,AutonomousProgram program,String checkpoint,boolean settingsMatch,String scheduleStatus){
            this.present=present;this.program=program;this.checkpoint=checkpoint;this.settingsMatch=settingsMatch;this.scheduleStatus=scheduleStatus;
        }
    }
    private void check()throws IOException{if(stop.stopped())throw new InterruptedIOException("Cancelled");}
    private Map<String,Integer> listing()throws Exception{
        check();
        client.command(1283,null,ROOT);
        JSONArray array=client.command(1282,null," -D -S",10000).getJSONArray("listing");
        Map<String,Integer> found=new LinkedHashMap<>();
        for(int i=0;i<array.length();i++){
            JSONObject row=array.getJSONObject(i);
            Iterator<String> keys=row.keys();
            while(keys.hasNext()){
                String name=keys.next();
                if(!AutonomousProgram.FILE.equalsIgnoreCase(name)&&!AutonomousProgram.HEARTBEAT.equalsIgnoreCase(name)&&
                   !name.toUpperCase(Locale.ROOT).matches("[ANCS][0-9A-F]{7}\\.(SH|ASH|DAT|TXT)"))continue;
                Matcher m=SIZE.matcher(row.optString(name).trim());
                int size=-1;
                if(m.matches())try{size=Integer.parseInt(m.group(1));}catch(Exception ignored){}
                if(found.containsKey(name.toLowerCase(Locale.ROOT)))throw new IOException("Duplicate SD program name");
                found.put(name.toLowerCase(Locale.ROOT),size);
            }
        }
        return found;
    }
    public boolean hasStartupFile()throws Exception{
        return listing().containsKey(AutonomousProgram.FILE.toLowerCase(Locale.ROOT));
    }
    private byte[] read(String name,int size)throws Exception{
        if(size<1||size>LIMIT)throw new IOException("Camera program file has unsupported size");
        check();
        try(Socket s=data.open()){
            s.setSoTimeout(5000);
            JSONObject r=client.fileCommand(1285,name,new JSONObject().put("offset",0).put("fetch_size",size),5000);
            if(r.has("size")&&r.optLong("size",-1)!=size)throw new IOException("Camera file size changed");
            byte[] content=new byte[size];
            DataInputStream input=new DataInputStream(s.getInputStream());
            input.readFully(content);check();
            // The final event is asynchronous. Exact readback is the evidence.
            client.pump(YiClient.now()+200);
            return content;
        }
    }
    private static String md5(byte[] value)throws Exception{
        byte[] digest=MessageDigest.getInstance("MD5").digest(value);
        StringBuilder result=new StringBuilder();for(byte b:digest)result.append(String.format(Locale.ROOT,"%02x",b&255));return result.toString();
    }
    private void write(AutonomousProgram program,String name,byte[] content)throws Exception{
        byte[] expected=program.bundle().get(name);
        if(content.length<1||content.length>LIMIT||expected==null||!Arrays.equals(content,expected)||
           (AutonomousProgram.FILE.equals(name)&&AutonomousProgram.parse(content)==null))
            throw new IOException("Not a generated camera program");
        check();
        final boolean[] complete={false};
        client.setListener(event->{if(event.optInt("msg_id")==7&&"put_file_complete".equals(event.optString("type")))complete[0]=true;});
        try(Socket s=data.open()){
            s.setSoTimeout(5000);
            client.fileCommand(1286,name,new JSONObject().put("offset",0)
                .put("size",content.length).put("md5sum",md5(content)),5000);
            // Once the upload is accepted, finish this small transfer before cancellation.
            OutputStream out=s.getOutputStream();out.write(content);out.flush();
            long until=YiClient.now()+5000;
            while(!complete[0]&&YiClient.now()<until)client.pump(Math.min(until,YiClient.now()+150));
        }finally{client.setListener(m->{});}
    }
    public Inspection inspect(Map<String,String> actual,Map<String,List<String>> options)throws Exception{
        Map<String,Integer> files=listing();
        Integer size=files.get(AutonomousProgram.FILE.toLowerCase(Locale.ROOT));
        if(size==null)return new Inspection(false,null,"",false);
        if(size<=0||size>LIMIT)return new Inspection(true,null,"",false);
        AutonomousProgram p=AutonomousProgram.parse(read(AutonomousProgram.FILE,size));
        if(p==null)return new Inspection(true,null,"",false);
        // Verify all executable companions. A missing or altered helper must
        // never be described as a verified installed program.
        for(Map.Entry<String,byte[]> part:p.bundle().entrySet()){
            if(AutonomousProgram.FILE.equals(part.getKey()))continue;
            Integer n=files.get(part.getKey().toLowerCase(Locale.ROOT));
            if(n==null||n!=part.getValue().length||!Arrays.equals(read(part.getKey(),n),part.getValue()))
                return new Inspection(true,null,"",false);
        }
        boolean matches=false;
        try{matches=p.requiredSettings(options).entrySet().stream().allMatch(e->e.getValue().equals(actual.get(e.getKey())));}
        catch(IllegalArgumentException ignored){}
        String checkpoint="";
        Integer markerSize=files.get(AutonomousProgram.HEARTBEAT.toLowerCase(Locale.ROOT));
        if(markerSize!=null&&markerSize>0&&markerSize<128)try{
            String marker=new String(read(AutonomousProgram.HEARTBEAT,markerSize),java.nio.charset.StandardCharsets.UTF_8).trim();
            String[] lines=marker.split("\\s+");
            if(lines.length==2&&p.runtimeId().equals(lines[0])&&lines[1].matches("\\d{1,12}"))checkpoint=lines[1];
        }catch(Exception ignored){}
        String scheduleStatus="";
        if(p.schedule.scheduled()){
            String name=YiDailyScript.status(p);
            Integer n=files.get(name.toLowerCase(Locale.ROOT));
            if(n!=null&&n>0&&n<=128)try{
                String value=new String(read(name,n),java.nio.charset.StandardCharsets.UTF_8).trim();
                if(value.matches("scheduled-capture|outside-window|fallback:[a-z-]{1,48}"))scheduleStatus=value;
            }catch(Exception ignored){}
        }
        return new Inspection(true,p,checkpoint,matches,scheduleStatus);
    }
    public Inspection install(AutonomousProgram p,Map<String,String> actual,Map<String,List<String>> options)throws Exception{
        if(p.model!=CameraModel.YI)throw new IOException("No verified Lamax startup script mechanism");
        CameraMaintenance.requireIdle(actual);
        if(!"insert".equals(actual.get("sd_card_status"))||!"no-need".equals(actual.get("sdcard_need_format")))
            throw new IOException("Confirm a formatted SD card before installing a program");
        Map<String,String> required=p.requiredSettings(options);
        Map<String,byte[]> bundle=p.bundle();
        Inspection old=inspect(actual,options);
        if(old.present){
            if(old.program!=null&&Arrays.equals(old.program.script(),p.script())&&old.settingsMatch)return old;
            throw new IOException("An existing autoexec.ash is present. Power off, back it up and remove it before changing the program.");
        }
        // Never overwrite unknown companions. Reuse an exact, previously
        // uploaded companion only. Upload the actual boot file last.
        Map<String,Integer> existing=listing();
        for(Map.Entry<String,byte[]> part:bundle.entrySet()){
            if(AutonomousProgram.FILE.equals(part.getKey()))continue;
            Integer n=existing.get(part.getKey().toLowerCase(Locale.ROOT));
            if(n!=null&&(n!=part.getValue().length||!Arrays.equals(read(part.getKey(),n),part.getValue())))
                throw new IOException("A generated companion filename is already in use: "+part.getKey());
        }
        Map<String,String> previous=new LinkedHashMap<>();
        boolean uploadAttempted=false;
        try{
            for(Map.Entry<String,String> e:required.entrySet()){
                check();
                if(!actual.containsKey(e.getKey()))throw new IOException("Setting not reported: "+e.getKey());
                if(e.getValue().equals(actual.get(e.getKey())))continue;
                previous.put(e.getKey(),actual.get(e.getKey()));client.set(e.getKey(),e.getValue());
            }
            Map<String,String> verified=client.settings();
            for(Map.Entry<String,String> e:required.entrySet())
                if(!e.getValue().equals(verified.get(e.getKey())))throw new IOException("Boot setting was not applied: "+e.getKey());
            if(!old.present){
                // Recheck the root before writing, so a newly added script is not overwritten.
                if(listing().containsKey(AutonomousProgram.FILE.toLowerCase(Locale.ROOT)))
                    throw new IOException("Startup script appeared during installation; not overwritten");
                for(Map.Entry<String,byte[]> part:bundle.entrySet()){
                    String name=part.getKey();
                    Map<String,Integer> before=listing();
                    if(before.containsKey(AutonomousProgram.FILE.toLowerCase(Locale.ROOT)))
                        throw new IOException("Startup script appeared during installation; not overwritten");
                    Integer n=before.get(name.toLowerCase(Locale.ROOT));
                    if(n!=null){
                        if(n!=part.getValue().length||!Arrays.equals(read(name,n),part.getValue()))
                            throw new IOException("Companion changed: "+name);
                    }else{
                        if(AutonomousProgram.FILE.equals(name))uploadAttempted=true;
                        write(p,name,part.getValue());
                        Integer uploaded=listing().get(name.toLowerCase(Locale.ROOT));
                        if(uploaded==null||uploaded!=part.getValue().length||
                           !Arrays.equals(read(name,uploaded),part.getValue()))
                            throw new IOException("Upload readback did not match: "+name);
                    }
                }
            }
            Inspection result=inspect(client.settings(),options);
            if(result.program==null||!Arrays.equals(result.program.script(),p.script())||!result.settingsMatch)
                throw new IOException("Startup program readback did not match");
            return result;
        }catch(Exception e){
            List<Map.Entry<String,String>> changes=new ArrayList<>(previous.entrySet());Collections.reverse(changes);
            boolean rollback=true;
            for(Map.Entry<String,String> entry:changes)try{client.set(entry.getKey(),entry.getValue());}
            catch(Exception ignored){rollback=false;}
            if(uploadAttempted)throw new IOException("Installation not verified. Do not reboot. Inspect or remove autoexec.ash from the SD card. "+e.getMessage(),e);
            if(!rollback)throw new IOException("Boot setting rollback was not verified. Check camera settings. "+e.getMessage(),e);
            throw e;
        }
    }
    public void remove(Inspection verified)throws Exception{
        if(verified.program==null)throw new IOException("Only an unchanged app-generated script can be removed");
        // Compare again immediately before deletion. Never delete an unknown script.
        Map<String,Integer> root=listing();Integer size=root.get(AutonomousProgram.FILE.toLowerCase(Locale.ROOT));
        if(size==null||!Arrays.equals(read(AutonomousProgram.FILE,size),verified.program.script()))
            throw new IOException("Startup file changed; not removed");
        check();client.command(1281,null,AutonomousProgram.FILE);
        if(listing().containsKey(AutonomousProgram.FILE.toLowerCase(Locale.ROOT)))throw new IOException("Removal not verified");
    }
}
