package cz.actioncam;

import java.io.*;
import java.net.*;

/** Bounded, read-only JPEG HTTP transfer. Network routing is injected by Android or tests. */
public final class PhotoHttp {
    public static final long MAX_BYTES=64L*1024*1024;
    public interface Cancel {boolean cancelled();}
    public interface Progress {void bytes(long count,long expected);}
    private static void check(Cancel cancel) throws InterruptedIOException {
        if(Thread.currentThread().isInterrupted()||cancel.cancelled())throw new InterruptedIOException("Download cancelled");
    }
    private static void prepare(HttpURLConnection c){
        c.setConnectTimeout(5000);c.setReadTimeout(8000);
        c.setInstanceFollowRedirects(false);c.setUseCaches(false);
        c.setRequestProperty("Accept-Encoding","identity");
        c.setRequestProperty("Cache-Control","no-cache, no-store");
    }
    private static long length(HttpURLConnection c){
        try{return Long.parseLong(c.getHeaderField("Content-Length"));}catch(Exception ignored){return -1;}
    }
    private static void jpegHeader(int a,int b)throws IOException {
        if(a!=255||b!=216)throw new IOException("Camera did not return a JPEG image");
    }
    /** Fetch a small prefix to extract an embedded EXIF thumbnail when available. */
    public static byte[] prefix(HttpURLConnection c,int limit,Cancel cancel) throws IOException {
        if(limit<2||limit>512*1024)throw new IOException("Invalid thumbnail limit");
        prepare(c);c.setConnectTimeout(2500);c.setReadTimeout(2500);c.setRequestProperty("Range","bytes=0-"+(limit-1));
        try {
            check(cancel);
            int status=c.getResponseCode();
            if(status!=200&&status!=206)throw new IOException("Camera HTTP "+status);
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                int a=in.read(),b=in.read();jpegHeader(a,b);out.write(a);out.write(b);
                byte[] buf=new byte[8192];
                while(out.size()<limit) {
                    check(cancel);int n=in.read(buf,0,Math.min(buf.length,limit-out.size()));
                    if(n<0)break;if(n>0)out.write(buf,0,n);
                }
                return out.toByteArray();
            }
        }finally{c.disconnect();}
    }
    /** Writes the original bytes, checking type, length, size limit and cancellation. */
    public static long transfer(HttpURLConnection c,long listedBytes,OutputStream out,Cancel cancel,Progress progress) throws IOException {
        if(listedBytes>MAX_BYTES)throw new IOException("Photo exceeds the 64 MiB limit");
        prepare(c);
        try {
            check(cancel);
            int status=c.getResponseCode();
            if(status!=200)throw new IOException("Camera HTTP "+status);
            long header=length(c);
            if(header>MAX_BYTES)throw new IOException("Photo exceeds the 64 MiB limit");
            if(listedBytes>0&&header>=0&&header!=listedBytes)
                throw new IOException("Photo length changed on camera; refresh the folder");
            long expected=listedBytes>0?listedBytes:header;
            try(InputStream in=new BufferedInputStream(c.getInputStream())){
                int a=in.read(),b=in.read();jpegHeader(a,b);out.write(a);out.write(b);
                long total=2;int previous=a,last=b;
                byte[] buf=new byte[65536];
                while(true){
                    check(cancel);
                    int n=in.read(buf);if(n<0)break;if(n==0)continue;
                    total+=n;
                    if(total>MAX_BYTES||(expected>0&&total>expected))throw new IOException("Unexpected photo length");
                    if(n>=2){previous=buf[n-2]&255;last=buf[n-1]&255;}
                    else{previous=last;last=buf[0]&255;}
                    out.write(buf,0,n);progress.bytes(total,expected);
                }
                check(cancel);
                if(expected>0&&total!=expected)throw new EOFException("Incomplete photo ("+total+" of "+expected+" bytes)");
                if(expected<=0&&(previous!=255||last!=217))throw new IOException("JPEG ending could not be verified");
                out.flush();return total;
            }
        }finally{c.disconnect();}
    }
}
