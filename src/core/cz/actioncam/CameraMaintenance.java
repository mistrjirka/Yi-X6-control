package cz.actioncam;

import java.io.*;
import java.util.*;
import org.json.*;

public final class CameraMaintenance {
    private CameraMaintenance() {}
    public static final class Card {
        public final String inserted, format;
        public final Long total, free;
        Card(String inserted,String format,Long total,Long free) {
            this.inserted=inserted;this.format=format;this.total=total;this.free=free;
        }
        public String issue() {
            if(!inserted.isEmpty()&&!inserted.equals("insert"))return "SD card not ready (status: "+inserted+"). Power off and reseat it if necessary.";
            if(!format.isEmpty()&&!format.equals("no-need"))return "SD card requires formatting (status: "+format+"). Use Format SD card after backing it up.";
            if(total!=null&&total<=0)return "SD card reports zero capacity. Check the card or format it.";
            if(free!=null&&free<=0)return "SD card reports no free space. Back up files and free space.";
            return null;
        }
        public boolean confirmedReady() {
            return "insert".equals(inserted)&&"no-need".equals(format)
                &&total!=null&&total>0&&free!=null&&free>0;
        }
    }
    private static Long space(YiClient client,String type,CaptureRunner.Sink sink) throws Exception {
        try {
            JSONObject r=client.command(5,type,null);
            long n=r.optLong("param",-1);
            if(n<0){sink.log("SD "+type+" capacity not reported");return null;}
            return n;
        } catch(YiClient.Rejected e) {
            sink.log("SD "+type+" capacity unavailable: "+e.getMessage());return null;
        }
    }
    public static Card readCard(YiClient client,Map<String,String> settings,CaptureRunner.Sink sink) throws Exception {
        String inserted=settings.getOrDefault("sd_card_status","");
        String format=settings.getOrDefault("sdcard_need_format","");
        sink.log("SD status: "+(inserted.isEmpty()?"unknown":inserted)+", format: "+(format.isEmpty()?"unknown":format));
        Long total=space(client,"total",sink),free=space(client,"free",sink);
        // Firmware references disagree about capacity units. Report raw values and percentage.
        if(total!=null&&free!=null&&total>0)
            sink.log("SD free: "+String.format(Locale.ROOT,"%.1f%%",100.0*free/total)+" (raw free "+free+", total "+total+")");
        Card card=new Card(inserted,format,total,free);
        String issue=card.issue();
        if(issue!=null)sink.log("SD WARNING: "+issue);
        else if(card.confirmedReady())sink.log("SD ready");
        else sink.log("SD readiness not fully confirmed by firmware");
        return card;
    }
    public static void requireIdle(Map<String,String> original) throws IOException {
        String status=original.getOrDefault("app_status","");
        if(!Arrays.asList("idle","vf","operation_done").contains(status.toLowerCase(Locale.ROOT))||
           "on".equals(original.get("precise_cont_capturing"))||"on".equals(original.get("precise_self_running")))
            throw new IOException("Camera not confirmed idle. Stop existing capture first.");
    }
    public static void format(CaptureRunner.Connector connector,CaptureRunner.Sink sink) throws Exception {
        try(YiClient client=connector.openClient(m->{
            if(m.optInt("msg_id")==7)sink.log("Camera event: "+m.optString("type")+" "+m.optString("param"));
        })) {
            client.login();
            try {
                Map<String,String> settings=client.settings();
                requireIdle(settings);
                if(!"insert".equals(settings.get("sd_card_status")))
                    throw new IOException("Camera does not confirm an inserted SD card. Power off, reseat the card, and try again.");
                sink.log("Formatting SD card. Do not remove card or power off.");
                try {client.command(4,null,null,120000);}
                catch(java.net.SocketTimeoutException e) {
                    throw new IOException("Format result unknown. Do not retry until you check SD status.",e);
                }
                sink.log("Camera acknowledged format. Checking SD status...");
                Card card=null;
                for(int attempt=0;attempt<5;attempt++) {
                    if(attempt>0)client.pump(YiClient.now()+1000);
                    card=readCard(client,client.settings(),sink);
                    if(card.confirmedReady()){
                        if(YiMediaDelete.empty(client,()->false)){sink.log("FORMAT COMPLETE: card ready; no media listed");return;}
                        sink.log("Card ready, but camera still lists media. Checking again...");
                    }
                }
                throw new IOException("Format acknowledged, but empty media listing and card readiness were not verified. Restart camera and check SD card.");
            } finally {try {client.command(258,null,null);}catch(Exception ignored){}}
        }
    }
    public static void preview(CaptureRunner.Connector connector,CaptureRunner.Sink sink,CaptureRunner.Stop stop,Runnable ready) throws Exception {
        try(YiClient client=connector.openClient(m->{})) {
            boolean started=false,changed=false;
            client.login();
            try {
                Map<String,String> settings=client.settings();
                sink.log("Connected: firmware "+settings.getOrDefault("sw_version","unknown")+", hardware "+settings.getOrDefault("hw_version","unknown"));
                requireIdle(settings);
                if(stop.stopped())return;
                try {
                    JSONObject battery=client.command(13,null,null);
                    sink.log("Battery/power: "+battery.optString("param")+"% ("+battery.optString("type")+")");
                }catch(YiClient.Rejected ignored){}
                try{readCard(client,settings,sink);}catch(YiClient.Rejected ignored){}
                if(stop.stopped())return;
                if("off".equals(settings.get("preview_status"))) {
                    changed=true;client.set("preview_status","on");
                }
                started=true;
                client.command(259,null,"none_force",10000);
                sink.log("Camera live stream enabled");
                ready.run();
                while(!stop.stopped())client.pump(YiClient.now()+200);
            } finally {
                if(started)try{client.command(260,null,null);}catch(Exception e){sink.log("Preview stop not confirmed: "+e.getMessage());}
                if(changed)try{client.set("preview_status","off");}catch(Exception e){sink.log("Preview setting restore failed: "+e.getMessage());}
                try{client.command(258,null,null);}catch(Exception ignored){}
            }
        }
    }
}
