package cz.actioncam;
import java.nio.*;
import java.util.*;
public final class ThumbnailProbe {
    static byte[] embedded(boolean little){
        ByteBuffer b=ByteBuffer.allocate(48).order(little?ByteOrder.LITTLE_ENDIAN:ByteOrder.BIG_ENDIAN);
        b.put((byte)(little?'I':'M')).put((byte)(little?'I':'M')).putShort((short)42).putInt(8);
        b.putShort((short)0).putInt(14);
        b.putShort((short)2);
        b.putShort((short)0x201).putShort((short)4).putInt(1).putInt(44);
        b.putShort((short)0x202).putShort((short)4).putInt(1).putInt(4);
        b.putInt(0).put(new byte[]{(byte)255,(byte)216,(byte)255,(byte)217});
        ByteBuffer jpeg=ByteBuffer.allocate(62);
        jpeg.putShort((short)0xffd8).putShort((short)0xffe1).putShort((short)56);
        jpeg.put(new byte[]{69,120,105,102,0,0}).put(b.array()).putShort((short)0xffd9);
        return jpeg.array();
    }
    static void check(boolean valid,byte[] image){
        byte[] expected={(byte)255,(byte)216,(byte)255,(byte)217};
        byte[] got=JpegThumbnail.extract(image);
        if(valid?!Arrays.equals(expected,got):got!=null)throw new AssertionError("Unexpected EXIF thumbnail");
    }
    public static void main(String[] args){
        check(true,embedded(true));check(true,embedded(false));
        check(false,new byte[]{(byte)255,(byte)216,(byte)255,(byte)217});
        byte[] bad=embedded(true);bad[36]=0;bad[37]=0;bad[38]=0;bad[39]=0;
        // Thumbnail length field lives at TIFF offset 36, i.e. overall offset 48.
        bad=embedded(true);Arrays.fill(bad,48,52,(byte)255);check(false,bad);
        bad=embedded(true);Arrays.fill(bad,36,40,(byte)255);check(false,bad);
        check(false,Arrays.copyOf(embedded(true),30));check(false,null);
        int n=7;
        Random random=new Random(42);
        for(int i=0;i<500;i++){
            byte[] data=embedded(i%2==0);
            data[random.nextInt(data.length)]=(byte)random.nextInt(256);
            JpegThumbnail.extract(data);
        }
        System.out.println(n+"/"+n+" EXIF thumbnail cases passed; 500 mutated inputs handled");
    }
}
