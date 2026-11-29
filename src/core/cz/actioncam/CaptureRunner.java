package cz.actioncam;

import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

public final class CaptureRunner {
    public interface Connector {
        Socket open() throws Exception;
        default YiClient openClient(YiClient.Listener listener)throws Exception {
            return new YiClient(open(),listener);
        }
    }
    public interface Sink { void log(String message); }
    public interface Stop { boolean stopped(); }
    public interface Progress {
        default void groupStarted(int group){}
        default void groupFinished(int group,long saved,int expected,String evidence,boolean cancelled){}
    }
    private final Connector connector;
    private final Sink sink;
    private final Stop stop;
    private final Progress progress;
    private final Set<String> seen = new LinkedHashSet<>();
    private long confirmed=0;
    private boolean nativeOwned=false;
    private long groupStart=-1;
    private boolean nativeComplete=false;
    private long nativeStartEventAt=-1;
    private long lastPhotoAt=0;
    public CaptureRunner(Connector connector,Sink sink,Stop stop) {
        this(connector,sink,stop,new Progress(){});
    }
    public CaptureRunner(Connector connector,Sink sink,Stop stop,Progress progress){
        this.connector=connector;this.sink=sink;this.stop=stop;this.progress=progress;
    }
    private void event(JSONObject m) {
        String type=m.optString("type");
        if(m.optInt("msg_id")==7 && groupStart>=0 &&
          ("start_photo_capture".equals(type)||"precise_capture_data_ready".equals(type)||
           "precise_cont_complete".equals(type)||"precise_cont_capture_data_ready".equals(type))) {
            sink.log("+"+(YiClient.now()-groupStart)+" ms: "+type+" "+m.optString("param"));
            if("precise_cont_complete".equals(type))nativeComplete=true;
            if("start_photo_capture".equals(type)&&nativeStartEventAt<0)nativeStartEventAt=YiClient.now();
        }
        if(m.optInt("msg_id")==7 && "photo_taken".equals(type)) {
            String path=m.optString("param");
            if(path.isEmpty()||seen.add(path)) {
                if(seen.size()>256) seen.remove(seen.iterator().next());
                confirmed++;lastPhotoAt=YiClient.now();
                sink.log("Saved notification #"+confirmed+": "+path+
                    (groupStart>=0?" (+"+(lastPhotoAt-groupStart)+" ms)":""));
            }
        } else if(m.optInt("msg_id")==7 &&
                (type.contains("error")||type.contains("sdcard")||type.contains("sd_card")||
                 type.contains("capture_fail")||type.contains("photo_fail"))) {
            sink.log("Camera event: "+type+" "+m.optString("param"));
        }
    }
    private void waitUntil(YiClient client,long deadline) throws Exception {
        while(!stop.stopped() && YiClient.now()<deadline) client.pump(Math.min(deadline,YiClient.now()+100));
    }
    private void change(YiClient client,Map<String,String> original,Map<String,String> restore,String key,String value) throws Exception {
        String before=original.get(key);
        if(before==null) throw new IOException("Camera did not report "+key+"; refusing to change it");
        if(!before.equals(value)) {
            // Remember even if the acknowledgement is lost.
            restore.putIfAbsent(key,before);
            client.set(key,value);
            sink.log(key+" = "+value);
        }
    }
    public void run(CapturePlan plan) throws Exception {
        seen.clear(); confirmed=0;groupStart=-1;
        try(YiClient client=connector.openClient(this::event)) {
            Map<String,String> restore=new LinkedHashMap<>();
            client.login();
            try {
                Map<String,String> original=client.settings();
                sink.log("Connected: firmware "+original.getOrDefault("sw_version","unknown")+", hardware "+original.getOrDefault("hw_version","unknown"));
                sink.log("Photo mode: "+original.getOrDefault("capture_mode","unknown")+", system mode: "+original.getOrDefault("system_mode","unknown")+", camera state: "+original.getOrDefault("app_status","unknown"));
                try { JSONObject r=client.command(13,null,null); sink.log("Battery/power: "+r.optString("param")+"% ("+r.optString("type")+")"); }
                catch(YiClient.Rejected ignored) { sink.log("Battery status unsupported"); }
                CameraMaintenance.Card card=CameraMaintenance.readCard(client,original,sink);
                if(plan==null||stop.stopped()) return;
                CameraMaintenance.requireIdle(original);
                if(card.issue()!=null)throw new IOException(card.issue());
                if(original.containsKey("system_mode")&&!"capture".equals(original.get("system_mode"))) {
                    change(client,original,restore,"system_mode","capture");
                    Map<String,String> actual=client.settings();
                    if(!"capture".equals(actual.get("system_mode")))throw new IOException("Camera did not enter photo mode");
                    // Switching hardware mode can reset capture_mode: remember original then use readback.
                    if(original.get("capture_mode")!=null)restore.putIfAbsent("capture_mode",original.get("capture_mode"));
                    original.put("capture_mode",actual.get("capture_mode"));
                }
                if(plan.nativeTimer) {
                    JSONArray options=client.options("precise_cont_time");
                    String match=null;
                    for(int i=0;i<options.length();i++) {
                        String opt=options.getString(i);
                        try {
                            double ms=Double.parseDouble(opt.trim().toLowerCase(Locale.ROOT).replaceAll("(?:seconds?|secs?|s)$","").trim())*1000;
                            if(Math.abs(ms-plan.gapMs)<1) match=opt;
                        } catch(NumberFormatException ignored) {}
                    }
                    if(match==null) throw new IOException("Native interval unsupported: "+options);
                    change(client,original,restore,"precise_cont_time",match);
                    change(client,original,restore,"capture_mode","precise quality cont.");
                } else change(client,original,restore,"capture_mode","precise quality");
                if(original.containsKey("auto_power_off")) change(client,original,restore,"auto_power_off","off");
                else sink.log("Auto-power-off setting not reported; disable it on camera if needed.");
                Set<String> previousFiles=null;
                if(plan.nativeTimer) {
                    try {
                        previousFiles=CardFiles.snapshot(client);
                        sink.log("Card verification: "+previousFiles.size()+" existing JPEGs");
                    } catch(Exception e) {
                        sink.log("Card inventory unavailable; using saved-photo events: "+e.getMessage());
                    }
                }
                long base=YiClient.now()+100;
                int group=0;
                while(!stop.stopped() && (plan.groups==0||group<plan.groups)) {
                    waitUntil(client,base);
                    if(stop.stopped()) break;
                    long next=base+plan.periodMs;
                    long before=confirmed;
                    int accepted=0, skipped=0;
                    group++;
                    groupStart=YiClient.now();nativeComplete=false;nativeStartEventAt=-1;lastPhotoAt=0;
                    progress.groupStarted(group);
                    sink.log("Group "+group+" started");
                    if(plan.nativeTimer) {
                        long actualStart=YiClient.now();
                        nativeOwned=true; // start may execute even if reply is lost
                        client.command(769,null,null);
                        sink.log("Native interval "+plan.gapMs+" ms; planned stop +"+(plan.nativeStopAt(actualStart)-actualStart)+" ms");
                        // Camera start notification can arrive after command receipt.
                        // Allow at most 2 s of start-delay compensation; never extend
                        // an unacknowledged or overdue capture indefinitely.
                        long stopAt=plan.nativeStopAt(actualStart);
                        while(!stop.stopped()&&YiClient.now()<stopAt) {
                            if(nativeStartEventAt>=actualStart&&nativeStartEventAt-actualStart<=2000)
                                stopAt=Math.min(next-100,plan.nativeStopAt(nativeStartEventAt));
                            waitUntil(client,Math.min(stopAt,YiClient.now()+50));
                        }
                        sink.log("Native stop sent at +"+(YiClient.now()-actualStart)+" ms");
                        client.command(770,null,null);
                        nativeOwned=false;
                        sink.log("Native start/stop acknowledged; target "+plan.count+" photos");
                    } else {
                        for(int i=0;i<plan.count&&!stop.stopped();i++) {
                            long target=plan.shotAt(base,i);
                            waitUntil(client,target);
                            if(stop.stopped()) break;
                            long late=YiClient.now()-target;
                            if(late>Math.min(100,plan.gapMs/2)) { skipped++; sink.log("Skipped late slot "+(i+1)+" ("+late+" ms)"); continue; }
                            try { client.command(769,null,null); accepted++; }
                            catch(YiClient.Rejected e) {
                                sink.log("Slot "+(i+1)+": "+e.getMessage());
                                if(e.code==-21||e.code==-14) {
                                    sink.log("Camera busy after previous photo. Use camera-timed mode for fast groups.");
                                    break;
                                }
                                if(e.code==-27||e.code==-28) {
                                    sink.log("Camera rejected capture; rechecking SD card and mode (error "+e.code+").");
                                    Map<String,String> state=client.settings();
                                    CameraMaintenance.readCard(client,state,sink);
                                    sink.log("System mode: "+state.get("system_mode")+", camera state: "+state.get("app_status"));
                                    break;
                                }
                            }
                        }
                    }
                    // The real v26L reports a single saved JPEG about four seconds
                    // after triggering. Native batches may report all files only after stopping.
                    long settle=Math.min(next, Math.max(YiClient.now(),base+(long)plan.count*plan.gapMs)+(plan.nativeTimer?15000:8000));
                    while(!stop.stopped()&&YiClient.now()<settle) {
                        if(confirmed-before>=plan.count && YiClient.now()-lastPhotoAt>=750 &&
                            (!plan.nativeTimer||nativeComplete||YiClient.now()-lastPhotoAt>=1500))break;
                        waitUntil(client,Math.min(settle,YiClient.now()+100));
                    }
                    long saved=confirmed-before;
                    String evidence="saved notifications";
                    if(plan.nativeTimer&&previousFiles!=null&&!stop.stopped()) {
                        try {
                            Set<String> files=CardFiles.snapshot(client);
                            if(!files.containsAll(previousFiles))throw new IOException("Existing JPEGs disappeared; inventory comparison uncertain");
                            Set<String> added=new HashSet<>(files);added.removeAll(previousFiles);
                            List<String> ordered=new ArrayList<>(added);Collections.sort(ordered);
                            for(String file:ordered)sink.log("New JPEG on SD: "+file);
                            if(saved!=added.size())sink.log("Event count "+saved+", card count "+added.size());
                            saved=added.size();evidence="JPEGs verified on SD";
                            previousFiles=files;
                        }catch(Exception e){
                            sink.log("Card verification unavailable: "+e.getMessage());
                            previousFiles=null;
                        }
                    }
                    sink.log("Group "+group+": "+(plan.nativeTimer?"native timer":accepted+" accepted, "+skipped+" late")+"; "+saved+"/"+plan.count+" "+evidence+(saved!=plan.count?" (verify SD card)":""));
                    progress.groupFinished(group,saved,plan.count,evidence,stop.stopped());
                    if(!plan.nativeTimer && saved!=plan.count && !stop.stopped()) {
                        sink.log(saved==0?"No saved photos confirmed. Stopping schedule; check SD card and capture errors.":"Incomplete group. Stopping schedule; select camera-timed capture for fast intervals.");
                        break;
                    }
                    if(plan.nativeTimer && saved!=plan.count && !stop.stopped()) {
                        sink.log("Native count mismatch. Stopping schedule; verify the SD card.");
                        break;
                    }
                    groupStart=-1;
                    base=next;
                    // Never replay missed groups in a burst.
                    while(base<YiClient.now()-100) { base+=plan.periodMs; sink.log("Skipped overdue group"); }
                }
            } finally {
                if(nativeOwned) {
                    try { client.command(770,null,null); nativeOwned=false; sink.log("Native capture stopped during cleanup"); }
                    catch(Exception e) { sink.log("WARNING: stop not confirmed. Stop camera manually: "+e.getMessage()); }
                }
                List<Map.Entry<String,String>> changes=new ArrayList<>(restore.entrySet());
                Collections.reverse(changes);
                if(!nativeOwned) for(Map.Entry<String,String> e:changes) {
                    try { client.set(e.getKey(),e.getValue()); sink.log("Restored "+e.getKey()); }
                    catch(Exception ex) { sink.log("Could not restore "+e.getKey()+": "+ex.getMessage()); break; }
                }
                try { client.command(258,null,null); } catch(Exception ignored) {}
            }
        }
    }
}
