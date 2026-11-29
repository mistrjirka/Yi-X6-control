package cz.actioncam;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;

/** Shared, compact camera-tool design tokens and native View helpers. */
final class Ui {
    final Context context;
    static final int BG=0xff111416, SURFACE=0xff1a1e22, FIELD=0xff272d32,
        INK=0xfff0f3f5, MUTED=0xffaeb9c2, ACCENT=0xff91d5ed, ON_ACCENT=0xff102f39,
        LINE=0xff303840, ERROR=0xffffb4a9, SUCCESS=0xff9ed5bd;
    Ui(Context c){context=c;}
    int dp(float v){return Math.round(v*context.getResources().getDisplayMetrics().density);}
    GradientDrawable shape(int color,float radius) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    GradientDrawable outline(int color,float radius,int border) {
        GradientDrawable d=shape(color,radius);d.setStroke(dp(1),border);return d;
    }
    LinearLayout column(){LinearLayout l=new LinearLayout(context);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(context);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    TextView text(String text,int sp,int color,boolean bold) {
        TextView t=new TextView(context);t.setText(text);t.setTextSize(sp);t.setTextColor(color);
        t.setFontFeatureSettings("tnum");t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        t.setIncludeFontPadding(true);return t;
    }
    void gap(LinearLayout parent,int h){View v=new View(context);parent.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    void line(LinearLayout parent){View v=new View(context);v.setBackgroundColor(LINE);parent.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    LinearLayout panel(LinearLayout parent){
        LinearLayout l=column();l.setBackground(shape(SURFACE,12));l.setPadding(dp(16),dp(14),dp(16),dp(14));
        parent.addView(l,new LinearLayout.LayoutParams(-1,-2));return l;
    }
    Button button(String text,int style,Runnable action) {
        Button b=new Button(context);
        b.setAllCaps(false);b.setText(text);b.setTextSize(15);b.setTypeface(Typeface.create("sans-serif-medium",0));
        b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(16),dp(8),dp(16),dp(8));
        b.setStateListAnimator(null);
        int color=style==1?ACCENT:style==2?0xff492b2b:FIELD;
        int fg=style==1?ON_ACCENT:style==2?ERROR:INK;
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
            new int[]{0xff77858f,fg}));
        GradientDrawable enabled=shape(color,12),disabled=shape(0xff252b30,12);
        android.graphics.drawable.StateListDrawable bg=new android.graphics.drawable.StateListDrawable();
        bg.addState(new int[]{-android.R.attr.state_enabled},disabled);bg.addState(new int[]{},enabled);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3290d1e9),bg,null));
        b.setOnClickListener(v->action.run());return b;
    }
    void full(LinearLayout parent,View v){parent.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    void half(LinearLayout parent,View v,boolean first){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        if(first)p.rightMargin=dp(8);parent.addView(v,p);
    }
    EditText field(String value,int inputType) {
        EditText e=new EditText(context);e.setSingleLine(true);e.setText(value);e.setTextSize(17);
        e.setTextColor(INK);e.setHintTextColor(MUTED);e.setInputType(inputType);e.setSelectAllOnFocus(true);
        e.setMinHeight(dp(52));e.setPadding(dp(12),dp(8),dp(12),dp(8));
        e.setBackground(outline(FIELD,12,LINE));return e;
    }
    void insets(View root,boolean padded){
        final int p=padded?dp(16):0;
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(p+i.getSystemWindowInsetLeft(),p+i.getSystemWindowInsetTop(),
                p+i.getSystemWindowInsetRight(),p+i.getSystemWindowInsetBottom());
            return i.consumeSystemWindowInsets();
        });
        root.requestApplyInsets();
    }
}
