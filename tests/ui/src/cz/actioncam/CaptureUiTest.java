package cz.actioncam;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import android.view.*;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Looper;
import org.robolectric.shadows.ShadowAlertDialog;
import android.widget.*;
import android.graphics.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, manifest=Config.NONE, qualifiers="w393dp-h873dp-xxhdpi", shadows=CaptureUiTest.StaticPathInterpolator.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CaptureUiTest {
  // Robolectric's API 36 native Path.approximate does not correctly inflate
  // the platform progress interpolator. This static-layout harness does not
  // exercise animations. Keep this workaround outside production source.
  @Implements(android.view.animation.PathInterpolator.class)
  public static class StaticPathInterpolator {
    @RealObject android.view.animation.PathInterpolator real;
    @Implementation protected void initPath(android.graphics.Path path) {
      org.robolectric.util.ReflectionHelpers.setField(real,"mX",new float[]{0f,1f});
      org.robolectric.util.ReflectionHelpers.setField(real,"mY",new float[]{0f,1f});
    }
    @Implementation protected float getInterpolation(float input) { return input; }
  }
  static final DailySchedule HOURS=new DailySchedule(Arrays.asList(new DailySchedule.Window(7*60,19*60)));
  static Object field(Object o,String name)throws Exception { Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o); }
  static void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
  static void soundsRender(MainActivity a)throws Exception {Method m=MainActivity.class.getDeclaredMethod("renderCameraSounds",boolean.class);m.setAccessible(true);m.invoke(a,false);}
  static void soundState(String value)throws Exception {
    CaptureService.checked=true;CaptureService.cameraSource="test-camera";
    Map<String,List<String>> options=Collections.singletonMap(CameraSounds.KEY,Arrays.asList("high","low","mute"));
    Field f=CameraSounds.class.getDeclaredField("state");f.setAccessible(true);f.set(null,new CameraSounds.State("test-camera",value,"",System.currentTimeMillis(),options));
  }
  static void page(MainActivity a,int p)throws Exception { Method m=MainActivity.class.getDeclaredMethod("choosePage",int.class);m.setAccessible(true);m.invoke(a,p); }
  static AutonomousProgram group(int seconds,DailySchedule hours){return new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.WINDOW,4,500,seconds,"","",hours,"");}
  static MainActivity bare(){MainActivity a=Robolectric.buildActivity(MainActivity.class).get();a.setTheme(android.R.style.Theme_Material_NoActionBar);return a;}
  static ProgramEditor editor(MainActivity a,AutonomousProgram p){return new ProgramEditor(a,new Ui(a),p,HOURS,ProgramRepository.get(),v->{});}
  static void radio(ProgramEditor e,String name)throws Exception {((RadioButton)field(e,name)).performClick();}
  static ActivityController<MainActivity> app(AutonomousProgram p){
    MainActivity initial=bare();new ProgramDraftStore(initial).save(p,2.8);
    ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);return c.create();
  }
  static ProgramEditor appEditor(MainActivity a)throws Exception{return (ProgramEditor)field(field(a,"programPanel"),"editor");}
  @Test public void groupSecondsSurviveOpenAndToggle()throws Exception{
    ProgramEditor e=editor(bare(),group(61,HOURS));assertEquals(61,e.value().periodSeconds);
    radio(e,"continuous");assertNotNull(e.value());assertEquals(61,e.value().periodSeconds);assertFalse(e.value().schedule.scheduled());
    radio(e,"scheduled");assertEquals(61,e.value().periodSeconds);assertEquals(HOURS.encode(),e.value().schedule.encode());
  }
  @Test public void unsupportedSingleCadenceShowsErrorWithoutChangingInput()throws Exception{
    AutonomousProgram p=new AutonomousProgram(CameraModel.YI,AutonomousProgram.Mode.CONTINUOUS,1,120000,120,"","",HOURS,"");
    ProgramEditor e=editor(bare(),p);assertEquals(120,e.value().periodSeconds);
    String initial=((EditText)field(e,"period")).getText().toString();radio(e,"continuous");
    assertNull(e.value());assertEquals(initial,((EditText)field(e,"period")).getText().toString());
    assertTrue(((TextView)field(e,"error")).getText().toString().contains("All-day single photos"));
    radio(e,"scheduled");assertEquals(120,e.value().periodSeconds);
  }
  @Test public void customHoursSurviveContinuousAndRecreation()throws Exception{
    DailySchedule custom=new DailySchedule(Arrays.asList(new DailySchedule.Window(8*60+17,16*60+43)));
    ActivityController<MainActivity> first=app(group(300,custom));MainActivity a=first.get();
    radio(appEditor(a),"continuous");assertFalse(new ProgramDraftStore(a).load(CameraModel.YI).program.schedule.scheduled());
    first.destroy();
    ActivityController<MainActivity> next=Robolectric.buildActivity(MainActivity.class);next.get().setTheme(android.R.style.Theme_Material_NoActionBar);next.create();
    ProgramEditor e=appEditor(next.get());assertFalse(e.value().schedule.scheduled());radio(e,"scheduled");
    assertEquals(custom.encode(),e.value().schedule.encode());next.destroy();
  }
  @Test public void blankStorageAssumptionDoesNotBlockCaptureSave()throws Exception{
    ActivityController<MainActivity> c=app(group(300,HOURS));MainActivity a=c.get();
    ((EditText)field(field(a,"programPanel"),"assumedMb")).setText("");
    ((EditText)field(appEditor(a),"period")).setText("7");
    ProgramDraftStore.Draft d=new ProgramDraftStore(a).load(CameraModel.YI);assertEquals(420,d.program.periodSeconds);assertEquals(2.8,d.mb,0.0);c.destroy();
  }
  @Test public void oddHalfSecondGroupHasActionableError()throws Exception{
    ProgramEditor e=editor(bare(),group(300,HOURS));((EditText)field(e,"count")).setText("3");assertNull(e.value());
    String error=((TextView)field(e,"error")).getText().toString();assertTrue(error.contains("even photo count"));assertTrue(error.contains("1 s spacing"));
  }
  @Test public void soundChoicesApplyOnlyOnExplicitAction()throws Exception{
    ActivityController<MainActivity> c=app(group(300,HOURS));MainActivity a=c.get();soundState("high");soundsRender(a);
    Button button=(Button)field(a,"cameraSounds");assertTrue(button.getText().toString().endsWith("Loud"));
    assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());button.performClick();idle();
    AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();ListView list=d.getListView();assertEquals(3,list.getAdapter().getCount());
    assertEquals("Muted",list.getAdapter().getItem(0));assertEquals("Quiet",list.getAdapter().getItem(1));assertEquals("Loud",list.getAdapter().getItem(2));
    list.performItemClick(null,0,0);assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();idle();Intent sent=Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();
    assertNotNull(sent);assertEquals("CAMERA_SOUND",sent.getAction());assertEquals("mute",sent.getStringExtra("setting_value"));assertEquals("test-camera",sent.getStringExtra("expected_source"));
    assertEquals("high",CameraSounds.get(ProgramRepository.get()).value);soundsRender(a);assertTrue(button.getText().toString().contains("Verifying"));c.destroy();
  }
  @Test public void soundFailureDoesNotShowSuccess()throws Exception{
    ActivityController<MainActivity> c=app(group(300,HOURS));MainActivity a=c.get();soundState("high");CameraSounds.failed("Readback rejected");soundsRender(a);
    assertFalse(((Button)field(a,"cameraSounds")).getText().toString().contains("Muted"));
    assertTrue(((TextView)field(a,"cameraSoundDetail")).getText().toString().contains("unverified"));c.destroy();
  }
  @Test public void disconnectedSoundReadUsesDedicatedAction()throws Exception{
    ActivityController<MainActivity> c=app(group(300,HOURS));MainActivity a=c.get();CaptureService.checked=false;soundsRender(a);
    ((Button)field(a,"cameraSounds")).performClick();idle();AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
    assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();idle();
    Intent sent=Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService();assertNotNull(sent);assertEquals("CAMERA_SOUND_READ",sent.getAction());c.destroy();
  }
  @Test public void normalFontScreens()throws Exception{screens(1.0f,"normal");}
  @Test public void largeFontScreens()throws Exception{screens(1.5f,"large");}
  void screens(float scale,String suffix)throws Exception{
    RuntimeEnvironment.setFontScale(scale);ActivityController<MainActivity> c=app(group(300,HOURS));MainActivity a=c.get();
    page(a,1);View shell=(View)field(a,"shell");layout(shell);checkText(shell);save(shell,"schedule-"+suffix+"-top");
    ProgramPanel panel=(ProgramPanel)field(a,"programPanel");ScrollView scroll=(ScrollView)panel.getChildAt(0);
    assertTrue("Schedule viewport remains scrollable",scroll.getHeight()>=450);
    scroll.scrollTo(0,new Ui(a).dp(260));save(shell,"schedule-"+suffix+"-hours");
    scroll.fullScroll(View.FOCUS_DOWN);layout(shell);save(shell,"schedule-"+suffix+"-bottom");
    Button action=(Button)field(panel,"primary");assertTrue(action.getHeight()>=new Ui(a).dp(48));
    int[] at=new int[2];action.getLocationInWindow(at);assertTrue(at[1]+action.getHeight()<=shell.getHeight());
    scroll.scrollTo(0,0);radio(appEditor(a),"continuous");layout(shell);checkText(shell);save(shell,"continuous-"+suffix);
    page(a,3);soundsRender(a);layout(shell);checkText(shell);save(shell,"settings-"+suffix+"-top");
    View[] pages=(View[])field(a,"pages");ScrollView settings=(ScrollView)pages[3];settings.fullScroll(View.FOCUS_DOWN);layout(shell);save(shell,"settings-"+suffix+"-bottom");
    soundState("mute");soundsRender(a);layout(shell);checkText(shell);save(shell,"settings-muted-"+suffix);
    ((Button)field(a,"cameraSounds")).performClick();AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
    View decor=dialog.getWindow().getDecorView();decor.measure(View.MeasureSpec.makeMeasureSpec(1100,View.MeasureSpec.AT_MOST),View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.AT_MOST));decor.layout(0,0,decor.getMeasuredWidth(),decor.getMeasuredHeight());
    checkText(decor);save(decor,"sounds-dialog-"+suffix);dialog.dismiss();
    c.destroy();
  }
  static void layout(View v){v.measure(View.MeasureSpec.makeMeasureSpec(1179,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2619,View.MeasureSpec.EXACTLY));v.layout(0,0,1179,2619);}
  static void checkText(View v){
    if(v.getVisibility()!=View.VISIBLE)return;
    if(v instanceof TextView && !(v instanceof EditText)){
      TextView t=(TextView)v;
      if(t.getLayout()!=null){
        int room=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom();
        assertTrue("Text clipped vertically: "+t.getText()+" layout="+t.getLayout().getHeight()+" room="+room,t.getLayout().getHeight()<=room+1);
        for(int i=0;i<t.getLineCount();i++)assertEquals("Ellipsized: "+t.getText(),0,t.getLayout().getEllipsisCount(i));
      }
    }
    if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)checkText(g.getChildAt(i));}
  }
  static void jump(View view){view.jumpDrawablesToCurrentState();if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++)jump(g.getChildAt(i));}}
  static void save(View view,String name)throws Exception{
    jump(view);
    Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));new File("screenshots").mkdirs();
    try(FileOutputStream out=new FileOutputStream("screenshots/"+name+".png")){assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));}
  }
}
