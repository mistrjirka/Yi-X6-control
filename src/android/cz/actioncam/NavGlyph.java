package cz.actioncam;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Four simple, consistent navigation line icons. */
final class NavGlyph extends Drawable {
    private final int kind;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    NavGlyph(int kind,int color,int size){this.kind=kind;p.setColor(color);setBounds(0,0,size,size);}
    void color(int c){p.setColor(c);invalidateSelf();}
    @Override public void draw(Canvas c){
        Rect b=getBounds();c.save();c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);
        p.setStrokeWidth(1.7f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);
        if(kind==0){
            Path q=new Path();q.moveTo(3,6);q.lineTo(7,6);q.lineTo(9,3.8f);q.lineTo(15,3.8f);q.lineTo(17,6);q.lineTo(21,6);
            q.quadTo(22,6,22,7);q.lineTo(22,19);q.quadTo(22,20,21,20);q.lineTo(3,20);q.quadTo(2,20,2,19);q.lineTo(2,7);q.quadTo(2,6,3,6);c.drawPath(q,p);
            c.drawCircle(12,13,4,p);
        }else if(kind==1){
            c.drawCircle(12,13,8.5f,p);c.drawLine(9,2,15,2,p);c.drawLine(12,4,12,2,p);
            c.drawLine(12,8,12,13,p);c.drawLine(12,13,15.5f,15,p);c.drawLine(18,5,20,3,p);
        }else if(kind==2){
            c.drawRoundRect(2.5f,3.5f,21.5f,20.5f,2,2,p);c.drawCircle(8,9,2,p);
            Path q=new Path();q.moveTo(3,17);q.lineTo(9,12);q.lineTo(13,15.5f);q.lineTo(17.5f,10);q.lineTo(21,14);c.drawPath(q,p);
        }else{
            for(int i=0;i<3;i++){float y=5+i*7;float x=i==1?15:8;c.drawLine(3,y,x-2.5f,y,p);c.drawLine(x+2.5f,y,21,y,p);c.drawCircle(x,y,2.5f,p);}
        }
        c.restore();
    }
    @Override public void setAlpha(int a){p.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
