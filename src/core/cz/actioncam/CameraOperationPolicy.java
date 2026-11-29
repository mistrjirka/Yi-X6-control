package cz.actioncam;

/** Camera commands are serialized, but background reads never lock the gallery.
 * Explicit actions may preempt preview work only after its session has closed.
 */
public final class CameraOperationPolicy {
    private CameraOperationPolicy(){}
    public static boolean thumbnail(String action){return "THUMBNAILS".equals(action);}
    public static boolean preemptible(String action,boolean cancelled){
        return thumbnail(action)||"PREVIEW".equals(action)||("PREVIEW_FILE".equals(action)&&cancelled);
    }
    public static boolean mayQueue(String active,String incoming,boolean cancelled,boolean alreadyQueued){
        if(alreadyQueued||thumbnail(incoming)||!preemptible(active,cancelled))return false;
        return !active.equals(incoming)||("PREVIEW_FILE".equals(active)&&cancelled);
    }
    public static boolean blocksGallery(String active,boolean cancelled,boolean queued){
        return queued||(!active.isEmpty()&&!thumbnail(active)&&!("PREVIEW_FILE".equals(active)&&cancelled));
    }
}
