package cz.actioncam;

import java.util.*;

/** UI-independent presentation rules. Installation, capture evidence and draft
 * configuration are independent facts. No UI action guesses camera state. */
final class ProgramOverview {
    enum Action { READ, INSTALL, START_GUIDE, CHANGE_GUIDE, MANUAL_GUIDE, LAMAX_START, LAMAX_STOP, EDIT }
    final String installed,activity,boot,next,reason;
    final Action action;
    final boolean installedVerified,fresh,matching;
    final AutonomousProgram resolved;
    private ProgramOverview(String installed,String activity,String boot,String next,String reason,
                            Action action,boolean installedVerified,boolean fresh,boolean matching,AutonomousProgram resolved){
        this.installed=installed;this.activity=activity;this.boot=boot;this.next=next;this.reason=reason;
        this.action=action;this.installedVerified=installedVerified;this.fresh=fresh;this.matching=matching;this.resolved=resolved;
    }
    static ProgramOverview from(CameraModel model,ProgramRepository.State s,AutonomousProgram draft,boolean connected){
        boolean fresh=connected&&s.model==model&&s.readAt>0&&s.error.isEmpty();
        if(model==CameraModel.LAMAX){
            LamaxCamera.State n=s.nativeState;
            String boot="Manual / Wi-Fi start";
            if(n==null)return new ProgramOverview("Camera configuration unknown","Not verified",boot,"Camera setup guide",
                "Check camera to discover remote control. Power-on startup is unsupported.",Action.MANUAL_GUIDE,false,fresh,false,null);
            String installed=n.running()?"Time-lapse mode":n.idle()?"Not capturing":"Mode not verified";
            String evidence=n.running()?"Camera reports active mode; photos not yet verified":n.idle()?"Camera reports idle":"Not verified";
            if(s.activity==ProgramRepository.Activity.NEW_PHOTOS)evidence="+"+s.newPhotos+" JPEGs since last check";
            boolean match=draft!=null&&s.program!=null&&draft.periodSeconds==s.program.periodSeconds&&
                (draft.resolution.isEmpty()||draft.resolution.equals(s.program.resolution))&&
                n.duration!=null&&n.duration==LamaxCamera.UNLIMITED;
            if(!fresh)return new ProgramOverview("Last read: "+installed,"Not currently verified",boot,"Check camera",
                "Read the camera again before sending a command.",Action.READ,false,false,match,null);
            if(n.running()){
                return new ProgramOverview(installed,evidence,boot,n.canStop?"Stop time-lapse":"Camera setup guide",
                    "Capture is camera-side. Verify that new photos appear after disconnecting.",
                    n.canStop?Action.LAMAX_STOP:Action.MANUAL_GUIDE,true,true,match,null);
            }
            if(n.canStart&&draft!=null&&n.supports(draft))
                return new ProgramOverview(installed,evidence,boot,"Start time-lapse",
                    "Starts native unlimited capture. Automatic power-on start is not supported.",
                    Action.LAMAX_START,true,true,match,draft);
            if(n.canStart)
                return new ProgramOverview(installed,evidence,boot,"Edit program",
                    "Choose an interval and resolution reported by the camera.",Action.EDIT,true,true,match,null);
            return new ProgramOverview(installed,evidence,boot,"Camera setup guide",
                "Remote unlimited photo time-lapse is not advertised. Use the camera menu.",
                Action.MANUAL_GUIDE,false,true,match,null);
        }
        String installed="Not checked",activity="Not verified",boot="Unknown";
        boolean verified=false,matching=false;
        AutonomousProgram resolved=null;String error="";
        try{
            if(draft==null)throw new IllegalArgumentException("Edit a valid program");
            String size=draft.resolution.isEmpty()?s.actual.getOrDefault("photo_size",""):draft.resolution;
            if(size.isEmpty())throw new IllegalArgumentException("Read camera resolution first");
            resolved=new AutonomousProgram(model,draft.mode,draft.count,draft.gapMs,draft.periodSeconds,size,draft.burst);
            resolved.requiredSettings(s.options);
        }catch(IllegalArgumentException e){error=e.getMessage();}
        switch(s.installed){
            case ABSENT:installed="Not installed";boot="No app program";break;
            case FOREIGN:installed="Unknown startup file";break;
            case MANAGED:
                installed=s.settingsMatch?"Installed":"Settings differ";
                boot=s.settingsMatch?"Automatic (next power-on)":"Not confirmed";
                verified=fresh&&s.settingsMatch&&s.program!=null;
                matching=resolved!=null&&s.program!=null&&s.program.id().equals(resolved.id());
                if(fresh&&s.settingsMatch){
                    switch(s.activity){
                        case NEW_PHOTOS:activity="+"+s.newPhotos+" JPEGs since last check";break;
                        case CHECKPOINT_ADVANCED:activity="Loop advanced; photos unverified";break;
                        case CHECKPOINT_SEEN:activity="Startup seen; capture unverified";break;
                        default:activity="Not verified";break;
                    }
                }
                break;
            default:break;
        }
        if(!fresh&&s.readAt>0){installed="Last read: "+installed;activity="Not currently verified";}
        if(!fresh||s.installed==ProgramRepository.Installed.UNKNOWN)
            return new ProgramOverview(installed,activity,boot,"Check camera","Check camera before installing.",
                Action.READ,verified,fresh,matching,resolved);
        if(s.installed==ProgramRepository.Installed.FOREIGN||
            (s.installed==ProgramRepository.Installed.MANAGED&&(!matching||!s.settingsMatch))){
            return new ProgramOverview(installed,activity,boot,"How to replace program","Power off before changing the startup file.",
                Action.CHANGE_GUIDE,verified,fresh,matching,resolved);
        }
        if(s.installed==ProgramRepository.Installed.MANAGED)
            return new ProgramOverview(installed,activity,boot,"Start / stop guide","Power-cycle to start. Verify capture before unattended use.",
                Action.START_GUIDE,verified,fresh,matching,resolved);
        if(!error.isEmpty())
            return new ProgramOverview(installed,activity,boot,"Edit program",error,
                Action.EDIT,verified,fresh,matching,resolved);
        return new ProgramOverview(installed,activity,boot,"Install program","Starts at next power-on, after installation is verified.",
            Action.INSTALL,verified,fresh,matching,resolved);
    }
    static String cadence(AutonomousProgram p){
        if(p==null)return "No program read";
        if(p.mode==AutonomousProgram.Mode.CONTINUOUS)return "1 photo / "+duration(p.periodSeconds);
        return (p.mode==AutonomousProgram.Mode.WINDOW?"Target ":"")+p.count+" photos / ~"+duration(p.periodSeconds);
    }
    static String duration(int seconds){
        if(seconds>=60&&seconds%60==0)return (seconds/60)+" min";
        return seconds+" s";
    }
    static String spacing(AutonomousProgram p){
        if(p.mode==AutonomousProgram.Mode.BURST)return p.burst;
        return java.math.BigDecimal.valueOf(p.gapMs,3).stripTrailingZeros().toPlainString()+" s";
    }
    static String resolution(AutonomousProgram p){
        return p.resolution.isEmpty()?"Current":p.resolution;
    }
    static String pattern(AutonomousProgram p){
        if(p.mode==AutonomousProgram.Mode.WINDOW)return "Timed group (experimental)";
        if(p.mode==AutonomousProgram.Mode.BURST)return "Native burst";
        return "Continuous time-lapse";
    }
}
