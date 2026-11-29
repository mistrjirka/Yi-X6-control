package cz.actioncam;
public final class OperationPolicyProbe {
    static int checks;
    static void expect(boolean v){if(!v)throw new AssertionError("policy "+checks);checks++;}
    public static void main(String[] args){
        expect(!CameraOperationPolicy.blocksGallery("THUMBNAILS",false,false));
        expect(!CameraOperationPolicy.blocksGallery("",false,false));
        expect(CameraOperationPolicy.blocksGallery("DOWNLOAD_FILES",false,false));
        expect(CameraOperationPolicy.blocksGallery("THUMBNAILS",false,true));
        expect(CameraOperationPolicy.blocksGallery("PREVIEW_FILE",false,false));
        expect(!CameraOperationPolicy.blocksGallery("PREVIEW_FILE",true,false));
        for(String action:new String[]{"LIST_FILES","PREVIEW_FILE","DOWNLOAD_FILES","PROGRAM_CHECK"})
            expect(CameraOperationPolicy.mayQueue("THUMBNAILS",action,false,false));
        expect(!CameraOperationPolicy.mayQueue("THUMBNAILS","THUMBNAILS",false,false));
        expect(!CameraOperationPolicy.mayQueue("THUMBNAILS","DOWNLOAD_FILES",false,true));
        expect(!CameraOperationPolicy.mayQueue("DOWNLOAD_FILES","PREVIEW_FILE",false,false));
        expect(!CameraOperationPolicy.mayQueue("PROGRAM_INSTALL","PREVIEW_FILE",false,false));
        expect(!CameraOperationPolicy.mayQueue("PREVIEW_FILE","PREVIEW_FILE",false,false));
        expect(CameraOperationPolicy.mayQueue("PREVIEW_FILE","PREVIEW_FILE",true,false));
        expect(CameraOperationPolicy.mayQueue("PREVIEW_FILE","DOWNLOAD_FILES",true,false));
        expect(CameraOperationPolicy.mayQueue("PREVIEW","SINGLE",false,false));
        System.out.println(checks+"/"+checks+" background request priority cases passed");
    }
}
