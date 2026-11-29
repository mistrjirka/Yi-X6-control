package cz.actioncam;

import java.util.Arrays;

/** Extract only a bounded JPEG thumbnail embedded in an EXIF APP1 segment.
 * Handles both TIFF byte orders and validates every offset against that segment.
 */
public final class JpegThumbnail {
    private JpegThumbnail(){}
    public static byte[] extract(byte[] jpeg){
        if(jpeg==null||jpeg.length<4||u(jpeg,0)!=255||u(jpeg,1)!=216)return null;
        int p=2;
        while(p+4<=jpeg.length){
            if(u(jpeg,p++)!=255)return null;
            while(p<jpeg.length&&u(jpeg,p)==255)p++;
            if(p>=jpeg.length)return null;
            int marker=u(jpeg,p++);
            if(marker==218||marker==217)return null;
            if(marker==1||(marker>=208&&marker<=215))continue;
            if(p+2>jpeg.length)return null;
            int length=(u(jpeg,p)<<8)|u(jpeg,p+1);
            if(length<2||p+length>jpeg.length)return null;
            int start=p+2,end=p+length;
            if(marker==225&&end-start>=14&&u(jpeg,start)==69&&u(jpeg,start+1)==120&&
                u(jpeg,start+2)==105&&u(jpeg,start+3)==102&&u(jpeg,start+4)==0&&u(jpeg,start+5)==0){
                byte[] thumb=tiff(jpeg,start+6,end);
                if(thumb!=null)return thumb;
            }
            p=end;
        }
        return null;
    }
    private static byte[] tiff(byte[] b,int base,int end){
        try{
            boolean le=u(b,base)==73&&u(b,base+1)==73;
            if(!le&&!(u(b,base)==77&&u(b,base+1)==77))return null;
            if(read(b,base+2,2,le,end)!=42)return null;
            int ifd0=offset(base,read(b,base+4,4,le,end),end,2);
            int n=(int)read(b,ifd0,2,le,end);
            int next=offset(ifd0+2,(long)n*12,end,4);
            long ifd1off=read(b,next,4,le,end);
            if(ifd1off==0)return null;
            int ifd1=offset(base,ifd1off,end,2);
            n=(int)read(b,ifd1,2,le,end);
            offset(ifd1+2,(long)n*12,end,0);
            long begin=-1,length=-1;
            for(int i=0;i<n;i++){
                int pos=ifd1+2+i*12;
                long tag=read(b,pos,2,le,end);
                if(tag!=0x0201&&tag!=0x0202)continue;
                if(read(b,pos+2,2,le,end)!=4||read(b,pos+4,4,le,end)!=1)continue;
                long value=read(b,pos+8,4,le,end);
                if(tag==0x0201)begin=value;else length=value;
            }
            if(begin<0||length<4||length>65536)return null;
            int from=offset(base,begin,end,(int)length);
            int to=from+(int)length;
            if(u(b,from)!=255||u(b,from+1)!=216||u(b,to-2)!=255||u(b,to-1)!=217)return null;
            return Arrays.copyOfRange(b,from,to);
        }catch(IllegalArgumentException ex){return null;}
    }
    private static int offset(int base,long offset,int end,int need){
        long result=base+offset;
        if(offset<0||result<base||result+need>end)throw new IllegalArgumentException("Invalid EXIF offset");
        return (int)result;
    }
    private static long read(byte[] b,int p,int size,boolean little,int end){
        if(p<0||(long)p+size>end)throw new IllegalArgumentException("Truncated EXIF");
        long result=0;
        for(int i=0;i<size;i++)result=(result<<8)|u(b,p+(little?size-1-i:i));
        return result;
    }
    private static int u(byte[] b,int p){return b[p]&255;}
}
