package cz.actioncam;

import android.content.Intent;
import android.content.Context;
import java.io.*;
import java.util.*;

/** The only camera-program/setting write path for Yi. The foreground worker owns this session. */
final class YiProgramActions {
    static boolean accepts(String action){
        return "PROGRAM_CHECK".equals(action)||"PROGRAM_INSTALL".equals(action)||"CAMERA_SETTING".equals(action)||
            CameraSounds.accepts(action)||"PHOTO_SIZE_TEST".equals(action);
    }
    static void run(Context context,String action,Intent request,VerifiedSession session,YiProgramStore.DataSocket data,String source,
                    CaptureRunner.Stop stop,CaptureRunner.Sink log)throws Exception{
        try(YiClient client=session.openClient(m->{})){
            client.login();
            try{
                Map<String,String> actual=client.settings();
                if(CameraSounds.accepts(action)){
                    CameraSounds.run(client,actual,"CAMERA_SOUND".equals(action),
                        request.getStringExtra("setting_value"),source,stop,log);
                    return;
                }
                Map<String,List<String>> options=YiSettings.readOptions(client,actual);
                CameraMaintenance.Card sd=CameraMaintenance.readCard(client,actual,log);
                long free=sd.free!=null&&sd.free>=0&&sd.free<=Long.MAX_VALUE/1024?sd.free*1024:-1;
                YiProgramStore store=new YiProgramStore(client,data,stop);
                YiProgramStore.Inspection inspection;
                if("PROGRAM_INSTALL".equals(action)){
                    if(!actual.getOrDefault("hw_version","").startsWith("YDXJ")&&
                       !actual.getOrDefault("sw_version","").startsWith("YDXJ"))
                        throw new IOException("Startup installation requires a recognized original Yi firmware.");
                    AutonomousProgram.Mode mode=AutonomousProgram.Mode.valueOf(request.getStringExtra("program_mode"));
                    String resolution=request.getStringExtra("resolution");
                    if(resolution==null||resolution.isEmpty())resolution=actual.getOrDefault("photo_size","");
                    if(resolution.isEmpty())throw new IOException("Camera resolution not reported");
                    AutonomousProgram program=new AutonomousProgram(CameraModel.YI,mode,request.getIntExtra("program_count",4),
                        request.getIntExtra("program_gap",500),request.getIntExtra("program_period",60),resolution,
                        request.getStringExtra("program_burst"),
                        DailySchedule.parse(request.getStringExtra("daily_windows")),"");
                    if(program.schedule.scheduled()){
                        // Changing the wall clock while any startup program may
                        // be executing is unsafe. Validate all boot settings first.
                        CameraMaintenance.requireIdle(actual);
                        if(store.hasStartupFile())throw new IOException("Power off and remove the old startup program before syncing the clock.");
                        if(sd.issue()!=null)throw new IOException(sd.issue());
                        program.requiredSettings(options);
                        program=program.withClockFloor(YiClock.sync(client,log));
                        actual=client.settings();
                    }
                    inspection=store.install(program,actual,options);
                    actual=client.settings();
                    log.log("Verified camera startup file "+program.id()+". Power-cycle manually to start it.");
                }else if("PHOTO_SIZE_TEST".equals(action)){
                    if(store.hasStartupFile())throw new IOException("Remove the old startup program before taking a test photo.");
                    PhotoSizeSample sample=YiPhotoSample.run(client,actual,options,request.getStringExtra("resolution"),stop,log);
                    new PhotoSampleStore(context).save(CameraModel.YI,source,sample);
                    FileTransfers.invalidate();
                    actual=client.settings();
                    sd=CameraMaintenance.readCard(client,actual,log);
                    free=sd.free!=null&&sd.free>=0&&sd.free<=Long.MAX_VALUE/1024?sd.free*1024:-1;
                    inspection=store.inspect(actual,options);
                }else if("CAMERA_SETTING".equals(action)){
                    String key=request.getStringExtra("setting_key"),value=request.getStringExtra("setting_value");
                    if(!Arrays.asList("buzzer_volume","led_mode","photo_quality","photo_stamp").contains(key))
                        throw new IOException("Unsupported camera setting");
                    CameraMaintenance.requireIdle(actual);
                    if(store.hasStartupFile())throw new IOException("Stop the camera-resident program before changing settings");
                    YiSettings.setVerified(client,key,value,options);actual=client.settings();
                    log.log("Verified setting "+key+" = "+value);
                    inspection=store.inspect(actual,options);
                }else inspection=store.inspect(actual,options);
                long photoCount=-1;
                if(inspection.program!=null)try{photoCount=CardFiles.snapshot(client).size();}catch(Exception e){log.log("JPEG inventory unavailable: "+e.getMessage());}
                ProgramRepository.update(CameraModel.YI,source,inspection,free,photoCount,actual,options);
            }finally{try{client.command(258,null,null);}catch(Exception ignored){}}
        }
    }
}
