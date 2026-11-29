package cz.actioncam;

import java.util.*;

/** One immutable snapshot of the last explicit camera read. Phone drafts live separately. */
final class ProgramRepository {
    enum Installed { UNKNOWN, ABSENT, MANAGED, FOREIGN, NOT_SUPPORTED }
    enum Activity { NOT_VERIFIED, CHECKPOINT_SEEN, CHECKPOINT_ADVANCED, NEW_PHOTOS }

    static final class State {
        final CameraModel model;
        final Installed installed;
        final AutonomousProgram program;
        final boolean settingsMatch;
        final String checkpoint,execution,error,source;
        final long freeBytes,readAt,photoCount,newPhotos;
        final Activity activity;
        final LamaxCamera.State nativeState;
        final Map<String,String> actual;
        final Map<String,List<String>> options;
        State(CameraModel model,Installed installed,AutonomousProgram program,boolean settingsMatch,String checkpoint,
              String execution,String error,String source,long freeBytes,long readAt,long photoCount,
              Map<String,String> actual,Map<String,List<String>> options){
            this(model,installed,program,settingsMatch,checkpoint,execution,error,source,freeBytes,readAt,photoCount,
                actual,options,Activity.NOT_VERIFIED,-1);
        }
        State(CameraModel model,Installed installed,AutonomousProgram program,boolean settingsMatch,String checkpoint,
              String execution,String error,String source,long freeBytes,long readAt,long photoCount,
              Map<String,String> actual,Map<String,List<String>> options,Activity activity,long newPhotos){
            this(model,installed,program,settingsMatch,checkpoint,execution,error,source,freeBytes,readAt,photoCount,
                actual,options,activity,newPhotos,null);
        }
        State(CameraModel model,Installed installed,AutonomousProgram program,boolean settingsMatch,String checkpoint,
              String execution,String error,String source,long freeBytes,long readAt,long photoCount,
              Map<String,String> actual,Map<String,List<String>> options,Activity activity,long newPhotos,LamaxCamera.State nativeState){
            this.nativeState=nativeState;this.activity=activity;this.newPhotos=newPhotos;
            this.model=model;this.installed=installed;this.program=program;this.settingsMatch=settingsMatch;
            this.checkpoint=checkpoint;this.execution=execution;this.error=error;this.source=source;
            this.freeBytes=freeBytes;this.readAt=readAt;this.photoCount=photoCount;
            this.actual=Collections.unmodifiableMap(new LinkedHashMap<>(actual));
            Map<String,List<String>> copy=new LinkedHashMap<>();
            for(Map.Entry<String,List<String>> e:options.entrySet())
                copy.put(e.getKey(),Collections.unmodifiableList(new ArrayList<>(e.getValue())));
            this.options=Collections.unmodifiableMap(copy);
        }
        boolean protectedCamera(){return installed==Installed.MANAGED||installed==Installed.FOREIGN;}
    }
    private static volatile State state=unknown(CameraModel.YI,"");
    private static State unknown(CameraModel model,String error){
        return new State(model,Installed.UNKNOWN,null,false,"","Not verified",error,"",-1,0,-1,
            Collections.emptyMap(),Collections.emptyMap());
    }
    static State get(){return state;}
    static synchronized void invalidate(CameraModel model){state=unknown(model,"");}
    static synchronized void failed(CameraModel model,String error){
        State old=state;
        String reason=error==null?"Read failed":error;
        if(old.model!=model||old.readAt==0){state=unknown(model,reason);return;}
        state=new State(model,old.installed,old.program,old.settingsMatch,old.checkpoint,
            "Last read only · current execution not verified",reason,old.source,old.freeBytes,
            old.readAt,old.photoCount,old.actual,old.options,Activity.NOT_VERIFIED,-1,old.nativeState);
    }
    static synchronized void markPresent(String source){
        State old=state;
        if(!source.equals(old.source)||!old.protectedCamera())
            state=new State(CameraModel.YI,Installed.FOREIGN,null,false,"","Check program before controlling camera","",source,
                -1,System.currentTimeMillis(),-1,Collections.emptyMap(),Collections.emptyMap());
    }
    static synchronized void update(CameraModel model,String source,YiProgramStore.Inspection inspection,
                                    long freeBytes,long photos,Map<String,String> actual,Map<String,List<String>> options){
        State old=state;
        Installed installed=!inspection.present?Installed.ABSENT:inspection.program==null?Installed.FOREIGN:Installed.MANAGED;
        String evidence=inspection.present?"Execution not verified":"No app-managed startup program";
        Activity activity=Activity.NOT_VERIFIED;long newPhotos=-1;
        if(inspection.program!=null&&!inspection.checkpoint.isEmpty()){
            activity=Activity.CHECKPOINT_SEEN;
            evidence="Camera checkpoint exists. Live execution not verified.";
            if(source.equals(old.source)&&old.program!=null&&old.program.id().equals(inspection.program.id())&&
               !old.checkpoint.isEmpty()&&!old.checkpoint.equals(inspection.checkpoint)){
                boolean forward=false;
                try{forward=Long.parseLong(inspection.checkpoint)>Long.parseLong(old.checkpoint);}catch(Exception ignored){}
                if(forward){
                    activity=Activity.CHECKPOINT_ADVANCED;
                    evidence="Camera checkpoint advanced since last read";
                    if(old.photoCount>=0&&photos>old.photoCount){
                        newPhotos=photos-old.photoCount;activity=Activity.NEW_PHOTOS;
                        evidence+=" · "+newPhotos+" new JPEGs";
                    }
                }
            }
        }
        Map<String,String> observed=new LinkedHashMap<>(actual);
        if(!inspection.scheduleStatus.isEmpty())observed.put("daily_status",inspection.scheduleStatus);
        state=new State(model,installed,inspection.program,inspection.settingsMatch,inspection.checkpoint,evidence,"",source,
            freeBytes,System.currentTimeMillis(),photos,observed,options,activity,newPhotos);
    }
    static synchronized void lamax(String source,long freeBytes,Map<String,String> reported){
        lamax(source,freeBytes,reported,null,-1);
    }
    static synchronized void lamax(String source,long freeBytes,Map<String,String> reported,LamaxCamera.State nativeState,long photos){
        State old=state;
        AutonomousProgram program=null;
        Map<String,List<String>> options=new LinkedHashMap<>();
        Map<String,String> actual=new LinkedHashMap<>(reported);
        String evidence="Native time-lapse state not reported";
        Activity activity=Activity.NOT_VERIFIED;long newPhotos=-1;
        if(nativeState!=null){
            List<String> intervals=new ArrayList<>();
            for(int i:nativeState.intervals)intervals.add(Integer.toString(i));
            options.put("lamax_intervals",intervals);options.put("photo_size",nativeState.sizes);
            actual.put("photo_size",nativeState.resolution);
            if(nativeState.mode!=null)actual.put("native_mode",Long.toString(nativeState.mode));
            if(nativeState.duration!=null)actual.put("duration",nativeState.duration==LamaxCamera.UNLIMITED?"Unlimited":nativeState.duration+" min");
            if(nativeState.interval!=null)try{
                int sec=Math.toIntExact(nativeState.interval);
                program=new AutonomousProgram(CameraModel.LAMAX,AutonomousProgram.Mode.CONTINUOUS,1,Math.multiplyExact(sec,1000),sec,
                    nativeState.resolution,"");
            }catch(RuntimeException ignored){}
            if(nativeState.running()){
                evidence="Camera reports active still time-lapse";
                if(old.model==CameraModel.LAMAX&&source.equals(old.source)&&old.nativeState!=null&&old.nativeState.running()&&
                    old.photoCount>=0&&photos>old.photoCount){
                    newPhotos=photos-old.photoCount;activity=Activity.NEW_PHOTOS;
                    evidence+=" · "+newPhotos+" new JPEGs";
                }
            }else if(nativeState.idle())evidence="Camera reports idle mode";
        }
        state=new State(CameraModel.LAMAX,Installed.NOT_SUPPORTED,program,false,"",evidence,"",source,freeBytes,
            System.currentTimeMillis(),photos,actual,options,activity,newPhotos,nativeState);
    }
}
