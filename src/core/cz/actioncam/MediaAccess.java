package cz.actioncam;

import java.io.*;
import java.util.*;

/** One authenticated media session. Shared gallery code owns validation and
 * storage. Drivers own protocol, connection and camera-side state changes. */
interface MediaAccess extends AutoCloseable {
    List<CameraMedia.Entry> list(String folder,CaptureRunner.Stop stop)throws Exception;
    List<CameraMedia.Entry> candidates(String folder,long[] handles,CaptureRunner.Stop stop)throws Exception;
    default void prepare(boolean thumbnails,CaptureRunner.Stop stop)throws Exception{}
    byte[] thumbnail(CameraMedia.Entry entry,CaptureRunner.Stop stop)throws Exception;
    void copy(CameraMedia.Entry entry,OutputStream out,boolean preview,CaptureRunner.Stop stop,
              CameraMedia.Progress progress)throws Exception;
    @Override void close()throws Exception;
}
