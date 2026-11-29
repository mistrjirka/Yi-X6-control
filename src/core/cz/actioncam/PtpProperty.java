package cz.actioncam;

import java.io.IOException;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** PIMA property descriptor/value codec. Only the data types used by the
 * supported camera settings are accepted; unknown descriptors are read-only. */
final class PtpProperty {
    final int code,type;
    final boolean writable;
    final Object current;
    final List<Object> allowed;
    private final long min,max,step;
    private final int form;
    private PtpProperty(int code,int type,boolean writable,Object current,List<Object> allowed,
                        int form,long min,long max,long step){
        this.code=code;this.type=type;this.writable=writable;this.current=current;
        this.allowed=Collections.unmodifiableList(new ArrayList<>(allowed));this.form=form;
        this.min=min;this.max=max;this.step=step;
    }
    private static ByteBuffer read(byte[] b){return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);}
    private static Object value(ByteBuffer b,int type){
        switch(type){
            case 2:return (long)(b.get()&255);
            case 4:return (long)(b.getShort()&65535);
            case 6:return b.getInt()&0xffffffffL;
            case 0xffff:
                int count=b.get()&255;
                if(count==0)return "";
                byte[] text=new byte[count*2];b.get(text);
                if(text[text.length-1]!=0||text[text.length-2]!=0)throw new IllegalArgumentException("Unterminated string");
                return new String(text,0,text.length-2,StandardCharsets.UTF_16LE);
            default:throw new IllegalArgumentException("Unsupported property data type "+type);
        }
    }
    static PtpProperty parse(byte[] bytes,int expected)throws IOException{
        try{
            ByteBuffer b=read(bytes);
            int code=b.getShort()&65535,type=b.getShort()&65535,access=b.get()&255;
            if(code!=expected||access>1)throw new IllegalArgumentException("Unexpected property descriptor");
            value(b,type);Object current=value(b,type);
            int form=b.get()&255;List<Object> allowed=new ArrayList<>();
            long min=0,max=0,step=0;
            if(form==2){
                int n=b.getShort()&65535;
                if(n>4096)throw new IllegalArgumentException("Too many property values");
                for(int i=0;i<n;i++)allowed.add(value(b,type));
            }else if(form==1){
                min=(Long)value(b,type);max=(Long)value(b,type);step=(Long)value(b,type);
                if(step<=0||min>max)throw new IllegalArgumentException("Invalid range");
            }else if(form!=0)throw new IllegalArgumentException("Unknown property form");
            if(b.hasRemaining())throw new IllegalArgumentException("Unexpected descriptor trailing data");
            return new PtpProperty(code,type,access==1,current,allowed,form,min,max,step);
        }catch(RuntimeException e){throw new IOException(String.format(Locale.ROOT,"Invalid PTP property %04X",expected),e);}
    }
    Object decode(byte[] bytes)throws IOException{
        try{
            ByteBuffer b=read(bytes);Object v=value(b,type);
            if(b.hasRemaining())throw new IllegalArgumentException("Unexpected value length");
            return v;
        }catch(RuntimeException e){throw new IOException("Malformed property readback",e);}
    }
    PtpProperty withCurrent(Object value){
        return new PtpProperty(code,type,writable,value,allowed,form,min,max,step);
    }
    boolean supports(Object v){
        if(form==2)return allowed.contains(v);
        if(form==1&&v instanceof Long){long n=(Long)v;return n>=min&&n<=max&&(n-min)%step==0;}
        // No advertised alternatives: do not infer valid writes.
        return current.equals(v);
    }
    boolean canSet(Object v){return current.equals(v)||writable&&supports(v);}
    List<String> stringChoices(){
        List<String> result=new ArrayList<>();
        if(!writable)return result;
        for(Object v:allowed)if(v instanceof String&&!((String)v).isEmpty())result.add((String)v);
        return result;
    }
    byte[] encode(Object v)throws IOException{
        if(!writable||!supports(v))throw new IOException("Camera did not advertise this writable value");
        if(type==0xffff&&v instanceof String){
            String text=(String)v;
            if(text.isEmpty())return new byte[]{0};
            byte[] raw=text.getBytes(StandardCharsets.UTF_16LE);
            if(raw.length/2>=255||text.indexOf(0)>=0)throw new IOException("Invalid PTP string");
            ByteBuffer b=ByteBuffer.allocate(raw.length+3);
            b.put((byte)(raw.length/2+1)).put(raw).putShort((short)0);return b.array();
        }
        if(!(v instanceof Long))throw new IOException("Invalid numeric property");
        long n=(Long)v;int bytes=type==2?1:type==4?2:type==6?4:0;
        if(bytes==0||n<0||n>(bytes==4?0xffffffffL:(1L<<(bytes*8))-1))throw new IOException("Value out of range");
        ByteBuffer b=ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if(bytes==1)b.put((byte)n);else if(bytes==2)b.putShort((short)n);else b.putInt((int)n);
        return b.array();
    }
}
