package cz.actioncam;

/** One explicit camera profile. Never guess a capture protocol from an IP address. */
public enum CameraModel {
    YI("Xiaomi Yi","192.168.42.1",7878,true),
    LAMAX("Lamax Action X6","192.168.1.1",15740,false);

    public final String label,host;
    public final int port;
    public final boolean nativeTiming;
    CameraModel(String label,String host,int port,boolean nativeTiming){
        this.label=label;this.host=host;this.port=port;this.nativeTiming=nativeTiming;
    }
    public static CameraModel parse(String value){
        return "LAMAX".equals(value)?LAMAX:YI;
    }
    public String previewUrl(String address){return previewUrl(address,0);}
    public String previewUrl(String address,int attempt){
        String base="rtsp://"+address+":554/";
        if(this==YI)return base+"live";
        if(attempt>=4)return base+"H264?W=640&H=480&BR=2000000&FPS=30";
        return base+"MJPG?W=720&H=400&Q=50&BR=5000000"+(attempt>=2?"/":"");
    }
}
