package cz.actioncam;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Standard PTP/IP transport with the older iCatch-compatible initiator name.
 * One serialized command channel, one event channel, bounded data reads.
 * Only explicitly scoped camera control writes; no delete, format or upload.
 */
public final class PtpIpClient implements AutoCloseable {
    public interface Connector {Socket open()throws Exception;}
    public static final int GET_DEVICE_INFO=0x1001, OPEN_SESSION=0x1002, CLOSE_SESSION=0x1003,
        GET_STORAGE_IDS=0x1004, GET_STORAGE_INFO=0x1005, GET_HANDLES=0x1007,
        GET_OBJECT_INFO=0x1008, GET_OBJECT=0x1009, GET_THUMB=0x100A,
        GET_PROP_DESC=0x1014, GET_PROP=0x1015, SET_PROP=0x1016, INITIATE_CAPTURE=0x100E;
    private static final int OK=0x2001, MAX_PACKET=16*1024*1024, MAX_INFO=2*1024*1024;
    private Socket command,events;
    private DataInputStream input;
    private OutputStream output;
    private volatile boolean closed=false;
    private boolean opened=false,broken=false;
    private int tx=0;
    private Thread eventThread;
    private PtpIpClient(){}
    public static final class Rejected extends IOException {
        public final int code;
        Rejected(int opcode,int code){super(String.format(Locale.ROOT,"PTP operation 0x%04X rejected (0x%04X)",opcode,code));this.code=code;}
    }
    private static ByteBuffer le(int size){return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);}
    private static ByteBuffer read(byte[] b){return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);}
    private static int u16(ByteBuffer b){return b.getShort()&0xffff;}
    private static long u32(ByteBuffer b){return b.getInt()&0xffffffffL;}
    private static byte[] ints(int... values){ByteBuffer b=le(values.length*4);for(int v:values)b.putInt(v);return b.array();}
    private static void send(OutputStream out,int type,byte[] body)throws IOException{
        out.write(ints(8+body.length,type));out.write(body);out.flush();
    }
    private static final class Header{
        final int type,size;Header(int type,int size){this.type=type;this.size=size;}
    }
    private static Header header(DataInputStream in)throws IOException{
        int size=Integer.reverseBytes(in.readInt()),type=Integer.reverseBytes(in.readInt());
        if(size<8||size>MAX_PACKET)throw new IOException("Invalid PTP/IP packet length "+size);
        return new Header(type,size-8);
    }
    private static byte[] body(DataInputStream in,Header h,int limit)throws IOException{
        if(h.size>limit)throw new IOException("Oversized PTP/IP response");
        byte[] b=new byte[h.size];in.readFully(b);return b;
    }
    public static PtpIpClient connect(Connector connector)throws Exception{
        PtpIpClient p=new PtpIpClient();
        try{
            p.command=connector.open();p.command.setSoTimeout(5000);p.command.setTcpNoDelay(true);
            p.input=new DataInputStream(new BufferedInputStream(p.command.getInputStream()));p.output=p.command.getOutputStream();
            byte[] name="localhost\0".getBytes(StandardCharsets.UTF_16LE);
            UUID guid=UUID.randomUUID();
            ByteBuffer init=le(16+name.length+4);
            init.putLong(guid.getMostSignificantBits()).putLong(guid.getLeastSignificantBits()).put(name).putInt(0x00010000);
            send(p.output,1,init.array());
            Header ack=header(p.input);byte[] a=body(p.input,ack,MAX_INFO);
            if(ack.type!=2||a.length<4)throw new IOException("Camera rejected PTP/IP initialization (packet "+ack.type+")");
            int connection=read(a).getInt();
            p.events=connector.open();p.events.setSoTimeout(5000);p.events.setTcpNoDelay(true);
            DataInputStream eventIn=new DataInputStream(new BufferedInputStream(p.events.getInputStream()));
            OutputStream eventOut=p.events.getOutputStream();
            send(eventOut,3,ints(connection));
            Header eventAck=header(eventIn);body(eventIn,eventAck,MAX_INFO);
            if(eventAck.type!=4)throw new IOException("Camera rejected PTP/IP event channel");
            // Do not close another app's session if the camera is busy.
            p.operation(OPEN_SESSION,null,0,()->false,(n,t)->{},1);
            p.opened=true;
            p.events.setSoTimeout(0);
            p.eventThread=new Thread(()->{
                try{
                    while(!p.closed){
                        Header h=header(eventIn);byte[] data=body(eventIn,h,MAX_INFO);
                        if(h.type==13)send(eventOut,14,new byte[0]);
                    }
                }catch(IOException ignored){}
            },"ptp-events");
            p.eventThread.setDaemon(true);p.eventThread.start();
            return p;
        }catch(Exception e){p.close();throw e;}
    }
    /** Stream the data phase. The response and total byte count must both agree. */
    private long operation(int opcode,OutputStream dest,long limit,CameraMedia.Cancel cancel,
                           CameraMedia.Progress progress,int... params)throws IOException{
        return transact(opcode,dest,limit,cancel,progress,null,params);
    }
    private synchronized long transact(int opcode,OutputStream dest,long limit,CameraMedia.Cancel cancel,
                                        CameraMedia.Progress progress,byte[] outgoing,int... params)throws IOException{
        if(closed||broken)throw new IOException("PTP/IP session is closed");
        if(cancel.cancelled())throw new InterruptedIOException("Cancelled");
        int transaction=opcode==OPEN_SESSION?0:++tx;
        ByteBuffer req=le(10+4*params.length);
        req.putInt(outgoing==null?1:2).putShort((short)opcode).putInt(transaction);for(int x:params)req.putInt(x);
        long total=0,announced=-1;boolean dataStarted=false,dataEnded=false;
        try{
            send(output,6,req.array());
            if(outgoing!=null){
                ByteBuffer start=le(12);start.putInt(transaction).putLong(outgoing.length);
                send(output,9,start.array());
                ByteBuffer end=le(4+outgoing.length);end.putInt(transaction).put(outgoing);
                send(output,12,end.array());
            }
            while(true){
                if(cancel.cancelled())throw new InterruptedIOException("Cancelled");
                Header h=header(input);
                if(h.type==9){
                    byte[] data=body(input,h,64);
                    if(data.length!=12||read(data).getInt()!=transaction||dataStarted)throw new IOException("Invalid PTP StartData");
                    announced=read(data).getLong(4);
                    if(announced<0||announced>limit||dest==null)throw new IOException("PTP object exceeds allowed size");
                    dataStarted=true;
                }else if(h.type==10||h.type==12){
                    if(!dataStarted||dataEnded||h.size<4)throw new IOException("Invalid PTP data phase");
                    if(Integer.reverseBytes(input.readInt())!=transaction)throw new IOException("Wrong PTP transaction");
                    int remaining=h.size-4;
                    if(total+remaining>limit||total+remaining>announced)throw new IOException("PTP object exceeds announced size");
                    byte[] buffer=new byte[65536];
                    while(remaining>0){
                        if(cancel.cancelled())throw new InterruptedIOException("Cancelled");
                        int n=Math.min(remaining,buffer.length);input.readFully(buffer,0,n);dest.write(buffer,0,n);remaining-=n;total+=n;
                        progress.update(total,announced);
                    }
                    if(h.type==12)dataEnded=true;
                }else if(h.type==7){
                    ByteBuffer response=read(body(input,h,64));
                    if(response.remaining()<6)throw new IOException("Short PTP response");
                    int code=u16(response);
                    if(response.getInt()!=transaction)throw new IOException("Wrong PTP response transaction");
                    if(code!=OK)throw new Rejected(opcode,code);
                    if(dataStarted&&(!dataEnded||total!=announced))throw new EOFException("Incomplete PTP data phase");
                    if(dest!=null&&!dataStarted)throw new EOFException("PTP response omitted data");
                    if(dest!=null)dest.flush();
                    return total;
                }else if(h.type==8){body(input,h,MAX_INFO);}
                else if(h.type==13){body(input,h,64);send(output,14,new byte[0]);}
                else throw new IOException("Unexpected PTP/IP packet "+h.type);
            }
        }catch(Rejected e){throw e;}
        catch(IOException e){broken=true;throw e;}
        catch(RuntimeException e){broken=true;throw new IOException("Invalid PTP/IP response",e);}
    }
    public byte[] data(int opcode,int... params)throws IOException{
        if(opcode!=GET_DEVICE_INFO&&opcode!=GET_STORAGE_IDS&&opcode!=GET_STORAGE_INFO&&opcode!=GET_HANDLES&&
           opcode!=GET_OBJECT_INFO&&opcode!=GET_PROP_DESC&&opcode!=GET_PROP)
            throw new IOException("Unsupported read-only PTP operation");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        operation(opcode,out,MAX_INFO,()->false,(n,t)->{},params);
        return out.toByteArray();
    }
    public long download(int handle,long expected,OutputStream dest,CameraMedia.Cancel stop,CameraMedia.Progress progress)throws IOException{
        if(expected<=0)throw new IOException("Unknown media size");
        long count=operation(GET_OBJECT,dest,expected,stop,progress,handle);
        if(count!=expected)throw new EOFException("Incomplete media: "+count+" of "+expected+" bytes");
        return count;
    }
    public byte[] thumb(int handle)throws IOException{return thumb(handle,()->false);}
    public byte[] thumb(int handle,CameraMedia.Cancel stop)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        operation(GET_THUMB,out,1024*1024,stop,(n,t)->{},handle);return out.toByteArray();
    }
    // Only the camera driver can invoke these mutations. The descriptor, enum
    // and readback are verified again in the same authenticated session.
    PtpProperty descriptor(int code)throws IOException{
        return PtpProperty.parse(data(GET_PROP_DESC,code),code);
    }
    Object property(PtpProperty desc)throws IOException{
        return desc.decode(data(GET_PROP,desc.code));
    }
    void setProperty(PtpProperty desc,Object desired)throws IOException{
        if(desc.code!=LamaxCamera.MODE&&desc.code!=LamaxCamera.INTERVAL&&
           desc.code!=LamaxCamera.DURATION&&desc.code!=LamaxCamera.IMAGE_SIZE)
            throw new IOException("Unsupported property write");
        if(desired.equals(property(desc)))return;
        byte[] value=desc.encode(desired);
        transact(SET_PROP,null,0,()->false,(n,t)->{},value,desc.code);
        if(!desired.equals(property(desc)))throw new IOException("Camera did not retain the requested value");
    }
    void triggerPhoto()throws IOException{
        operation(INITIATE_CAPTURE,null,0,()->false,(n,t)->{},0,0);
    }
    public static final class DeviceInfo {
        public final String maker,model,version,serial;
        public final Set<Integer> operations,properties;
        DeviceInfo(String maker,String model,String version,String serial,Set<Integer> operations,Set<Integer> properties){
            this.maker=maker;this.model=model;this.version=version;this.serial=serial;
            this.operations=Collections.unmodifiableSet(operations);this.properties=Collections.unmodifiableSet(properties);
        }
        public boolean supports(int operation){return operations.contains(operation);}
    }
    private static String string(ByteBuffer b){
        int n=b.get()&255;if(n==0)return "";
        byte[] text=new byte[n*2];b.get(text);
        if(text[text.length-1]!=0||text[text.length-2]!=0)throw new IllegalArgumentException("Unterminated PTP string");
        return new String(text,0,text.length-2,StandardCharsets.UTF_16LE);
    }
    private static Set<Integer> shorts(ByteBuffer b){
        long n=u32(b);if(n>4096||n*2>b.remaining())throw new IllegalArgumentException("Invalid PTP array");
        Set<Integer> result=new LinkedHashSet<>();for(int i=0;i<n;i++)result.add(u16(b));return result;
    }
    public static DeviceInfo parseDeviceInfo(byte[] bytes)throws IOException{
        try{
            ByteBuffer b=read(bytes);
            u16(b);u32(b);u16(b);string(b);u16(b);
            Set<Integer> operations=shorts(b);shorts(b);Set<Integer> properties=shorts(b);shorts(b);shorts(b);
            return new DeviceInfo(string(b),string(b),string(b),string(b),operations,properties);
        }catch(RuntimeException e){throw new IOException("Invalid PTP DeviceInfo",e);}
    }
    public DeviceInfo deviceInfo()throws IOException{return parseDeviceInfo(data(GET_DEVICE_INFO));}
    public static int[] parseIds(byte[] bytes)throws IOException{
        try{
            ByteBuffer b=read(bytes);long n=u32(b);
            if(n>200000||n*4>b.remaining())throw new IllegalArgumentException("Invalid handle array");
            int[] ids=new int[(int)n];for(int i=0;i<ids.length;i++)ids[i]=b.getInt();return ids;
        }catch(RuntimeException e){throw new IOException("Invalid PTP handle list",e);}
    }
    public int[] storageIds()throws IOException{return parseIds(data(GET_STORAGE_IDS));}
    public int[] handles(int storage,int format)throws IOException{return parseIds(data(GET_HANDLES,storage,format,0));}
    public static final class ObjectInfo{
        public final int storage,format;
        public final long bytes;
        public final String name,date;
        ObjectInfo(int storage,int format,long bytes,String name,String date){this.storage=storage;this.format=format;this.bytes=bytes;this.name=name;this.date=date;}
    }
    public ObjectInfo objectInfo(int handle)throws IOException{
        try{
            ByteBuffer b=read(data(GET_OBJECT_INFO,handle));int storage=b.getInt(),format=u16(b);u16(b);long bytes=u32(b);
            b.position(52);return new ObjectInfo(storage,format,bytes,string(b),string(b));
        }catch(RuntimeException e){throw new IOException("Invalid PTP ObjectInfo",e);}
    }
    public long[] storageInfo(int id)throws IOException{
        try{ByteBuffer b=read(data(GET_STORAGE_INFO,id));b.position(6);return new long[]{b.getLong(),b.getLong()};}
        catch(RuntimeException e){throw new IOException("Invalid PTP StorageInfo",e);}
    }
    public int battery()throws IOException{
        byte[] b=data(GET_PROP,0x5001);
        return b.length==1?b[0]&255:b.length==2?u16(read(b)):-1;
    }
    @Override public void close(){
        if(closed)return;
        if(opened&&!broken)try{
            command.setSoTimeout(1000);operation(CLOSE_SESSION,null,0,()->false,(n,t)->{});
        }catch(Exception ignored){}
        closed=true;
        if(events!=null)try{events.close();}catch(IOException ignored){}
        if(command!=null)try{command.close();}catch(IOException ignored){}
        if(eventThread!=null)try{eventThread.join(500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
