package cz.actioncam;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class YiClient implements AutoCloseable {
    public interface Listener { void event(JSONObject event); }
    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private Listener listener;
    private Map<String,String> initialSettings;
    private int token = 0, depth = 0;
    private boolean quoted, escaped;
    private final ByteArrayOutputStream frame = new ByteArrayOutputStream();
    public static long now() { return System.nanoTime()/1000000L; }
    public YiClient(Socket socket, Listener listener) throws IOException {
        this.socket = socket;
        this.listener = listener;
        socket.setTcpNoDelay(true);
        in = new BufferedInputStream(socket.getInputStream());
        out = socket.getOutputStream();
    }
    // TCP is a stream: preserve partial JSON and handle adjacent objects and quoted braces.
    private JSONObject read(long deadline) throws Exception {
        while (now() < deadline) {
            socket.setSoTimeout((int)Math.max(1, Math.min(200, deadline-now())));
            int c;
            try { c = in.read(); } catch (SocketTimeoutException e) { continue; }
            if (c == -1) throw new EOFException("Camera disconnected");
            if (depth == 0) {
                if (c != '{') continue;
                frame.reset(); depth = 1; quoted = false; escaped = false;
                frame.write(c); continue;
            }
            frame.write(c);
            if (frame.size() > 1048576) throw new IOException("Oversized camera response");
            if (quoted) {
                if (escaped) escaped = false;
                else if (c == 92) escaped = true;
                else if (c == 34) quoted = false;
            } else if (c == 34) quoted = true;
            else if (c == '{') depth++;
            else if (c == '}') {
                if (--depth == 0) return new JSONObject(new String(frame.toByteArray(), StandardCharsets.UTF_8));
            }
        }
        return null;
    }
    private JSONObject send(int id, String type, String param, int timeout) throws Exception {
        JSONObject q = new JSONObject().put("msg_id", id).put("token", token);
        if (type != null) q.put("type", type);
        if (param != null) q.put("param", param);
        return send(q,id,timeout);
    }
    private JSONObject send(JSONObject q,int id,int timeout)throws Exception{
        long deadline = now()+timeout;
        out.write(q.toString().getBytes(StandardCharsets.UTF_8)); out.flush();
        while (now() < deadline) {
            JSONObject m = read(deadline);
            if (m == null) break;
            if (m.optInt("msg_id", -1)==id && m.has("rval")) return m;
            listener.event(m);
        }
        throw new SocketTimeoutException("No reply to command "+id);
    }
    public static class Rejected extends IOException {
        public final int code;
        Rejected(int id, int code) { super("Camera rejected command "+id+" (rval="+code+")"); this.code=code; }
    }
    public JSONObject command(int id, String type, String param) throws Exception {
        return command(id,type,param,3000);
    }
    public JSONObject command(int id, String type, String param, int timeoutMs) throws Exception {
        JSONObject r = send(id,type,param,timeoutMs);
        if (r.getInt("rval") != 0) throw new Rejected(id,r.getInt("rval"));
        return r;
    }
    /** Only the two SD-file transfer commands may carry additional fields. */
    JSONObject fileCommand(int id,String name,JSONObject fields,int timeout)throws Exception{
        if(id!=1285&&id!=1286)throw new IOException("Invalid file operation");
        JSONObject q=new JSONObject().put("msg_id",id).put("token",token).put("param",name);
        Iterator<String> keys=fields.keys();
        while(keys.hasNext()){
            String key=keys.next();
            if(!Arrays.asList("offset","size","fetch_size","md5sum").contains(key))throw new IOException("Unexpected file field");
            q.put(key,fields.get(key));
        }
        JSONObject r=send(q,id,timeout);
        if(r.getInt("rval")!=0)throw new Rejected(id,r.getInt("rval"));
        return r;
    }
    public void setListener(Listener value) { listener=value; }
    public void reuseSettings(Map<String,String> value) {initialSettings=new LinkedHashMap<>(value);}
    public void login() throws Exception {
        if(token>0)return;
        token=0; token=command(257,null,null).getInt("param");
        if(token<=0) throw new IOException("Invalid camera session token");
    }
    public Map<String,String> settings() throws Exception {
        if(initialSettings!=null){
            Map<String,String> result=initialSettings;initialSettings=null;return result;
        }
        JSONArray array = command(3,null,null).getJSONArray("param");
        Map<String,String> result = new LinkedHashMap<>();
        for(int i=0;i<array.length();i++) {
            JSONObject obj=array.getJSONObject(i);
            Iterator<String> keys=obj.keys();
            while(keys.hasNext()) { String key=keys.next(); result.put(key,obj.optString(key)); }
        }
        return result;
    }
    public void set(String name,String value) throws Exception { initialSettings=null;command(2,name,value); }
    public JSONArray options(String name) throws Exception { return command(9,null,name).getJSONArray("options"); }
    public void pump(long deadline) throws Exception {
        while(now()<deadline) {
            JSONObject r=read(deadline);
            if(r==null) return;
            listener.event(r);
        }
    }
    @Override public void close() throws IOException { socket.close(); }
}
