package cz.actioncam;

import java.util.*;

/** Camera beeper state is independent of SD-card and capture-program inspection. */
final class CameraSounds {
    static final String KEY="buzzer_volume";
    private CameraSounds(){}
    static final class State {
        final String source,value,error;
        final long readAt;
        final Map<String,List<String>> options;
        State(String source,String value,String error,long readAt,Map<String,List<String>> options){
            this.source=source;this.value=value;this.error=error;this.readAt=readAt;
            this.options=Collections.singletonMap(KEY,choices(options));
        }
    }
    private static volatile State state=new State("","","",0,Collections.emptyMap());

    static boolean accepts(String action){
        return "CAMERA_SOUND".equals(action)||"CAMERA_SOUND_READ".equals(action);
    }
    static synchronized State get(ProgramRepository.State program){
        if(program.model==CameraModel.YI&&program.readAt>state.readAt&&program.error.isEmpty())
            state=new State(program.source,program.actual.getOrDefault(KEY,""),"",program.readAt,program.options);
        return state;
    }
    static synchronized void failed(String error){
        State old=state;
        state=new State(old.source,old.value,error==null?"Sound setting could not be verified":error,
            System.currentTimeMillis(),old.options);
    }
    private static synchronized void readback(String source,Map<String,String> actual,Map<String,List<String>> options){
        state=new State(source,actual.getOrDefault(KEY,""),"",System.currentTimeMillis(),options);
    }

    static String label(String value){
        if("mute".equals(value))return "Muted";
        if("low".equals(value))return "Quiet";
        if("high".equals(value))return "Loud";
        return value==null||value.isEmpty()?"Not reported":value;
    }

    static List<String> choices(Map<String,List<String>> options){
        List<String> advertised=options.getOrDefault(KEY,Collections.emptyList());
        List<String> values=new ArrayList<>();
        for(String value:Arrays.asList("mute","low","high"))
            if(advertised.contains(value))values.add(value);
        return Collections.unmodifiableList(values);
    }

    static Map<String,String> setVerified(YiClient client,String value,Map<String,List<String>> options)throws Exception{
        if(!choices(options).contains(value))throw new java.io.IOException("Camera did not offer this sound level");
        return YiSettings.setVerified(client,KEY,value,options);
    }

    static void run(YiClient client,Map<String,String> actual,boolean write,String value,String source,
                    CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        Map<String,String> sound=actual.containsKey(KEY)?Collections.singletonMap(KEY,actual.get(KEY)):Collections.emptyMap();
        Map<String,List<String>> options=YiSettings.readOptions(client,sound);
        if(stop.stopped())throw new java.io.InterruptedIOException("Cancelled");
        // Only this beeper field can be written. Busy rejection is surfaced;
        // capture mode, shutter, startup files, SD state and clock are untouched.
        if(write)actual=setVerified(client,value,options);
        readback(source,actual,options);
        log.log(actual.containsKey(KEY)?"Camera sounds readback: "+label(actual.get(KEY)):"Camera sound setting not reported");
    }

    static boolean fresh(State sound,CameraModel model,boolean connected,String source){
        return model==CameraModel.YI&&connected&&sound.readAt>0&&sound.error.isEmpty()&&
            source!=null&&!source.isEmpty()&&source.equals(sound.source);
    }
    static boolean fresh(ProgramRepository.State state,CameraModel model,boolean connected,String source){
        return model==CameraModel.YI&&state.model==model&&connected&&state.readAt>0&&state.error.isEmpty()&&
            source!=null&&!source.isEmpty()&&source.equals(state.source);
    }
}
