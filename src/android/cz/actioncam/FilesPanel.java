package cz.actioncam;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.time.Instant;
import java.time.ZoneId;

/** Small paged gallery. Preview reads are temporary. Only Download writes to phone storage. */
final class FilesPanel extends LinearLayout {
    interface Requests {Intent make(String action);}
    private static final int PAGE_SIZE=12;
    private final MainActivity activity;
    private final Ui ui;
    private final Requests requests;
    private final TextView path,detail,empty,selection,error,pageLabel;
    private final Button up,refresh,selectMode,selectPage,download,deleteSelected,deleteAll,stop,openLast,prev,next;
    private final LinearLayout pager,selectionBar;
    private final ProgressBar progress;
    private final GridView grid;
    private final FilesAdapter adapter;
    private final Set<String> selected=new LinkedHashSet<>();
    private final Set<Integer> triedPages=new HashSet<>();
    private List<CameraMedia.Entry> items=Collections.emptyList(),shown=Collections.emptyList();
    private String currentFolder="";
    private long revision=-1,thumbRevision=-1,finished=-1,previewToken=0;
    private int page=0;
    private long ageUpdated=-1;
    private boolean selecting,visible,loaded;
    private AlertDialog photoDialog;
    private ImageView previewImage;
    private TextView previewStatus,previewAge;
    private CameraMedia.Entry previewTarget;
    private String previewSource="";

    FilesPanel(MainActivity activity,Ui ui,Requests requests){
        super(activity);this.activity=activity;this.ui=ui;this.requests=requests;
        setOrientation(VERTICAL);setPadding(ui.dp(16),ui.dp(4),ui.dp(16),ui.dp(10));
        path=ui.text("SD card",16,Ui.INK,true);ui.full(this,path);
        detail=ui.text("Load photos from the camera.",13,Ui.MUTED,false);ui.full(this,detail);
        error=ui.text("",13,Ui.ERROR,false);error.setVisibility(GONE);ui.full(this,error);
        ui.gap(this,8);
        LinearLayout toolbar=ui.row();
        up=ui.button("Folders",0,()->load("",false));ui.half(toolbar,up,true);
        refresh=ui.button("Refresh",0,()->load(currentFolder,false));ui.half(toolbar,refresh,true);
        selectMode=ui.button("Select",1,this::toggleSelectionMode);ui.half(toolbar,selectMode,false);
        ui.full(this,toolbar);
        ui.gap(this,6);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);progress.setVisibility(GONE);ui.full(this,progress);
        FrameLayout body=new FrameLayout(activity);
        grid=new GridView(activity);
        grid.setNumColumns(GridView.AUTO_FIT);grid.setColumnWidth(ui.dp(145));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(ui.dp(8));grid.setHorizontalSpacing(ui.dp(8));
        grid.setSelector(new ColorDrawable(0x2291d5ed));grid.setClipToPadding(false);
        adapter=new FilesAdapter();grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent,view,pos,id)->{
            if(pos<0||pos>=shown.size())return;
            CameraMedia.Entry e=shown.get(pos);
            if(selecting&&!e.directory){if(!isBusy())toggle(e);return;}
            if(isBusy())return;
            if(e.directory)load(e.name,false);
            else if(e.photo())openPreview(e);
            else showVideo(e);
        });
        body.addView(grid,new FrameLayout.LayoutParams(-1,-1));
        empty=ui.text("No photos loaded.\nTap Refresh.",16,Ui.MUTED,false);
        empty.setGravity(Gravity.CENTER);empty.setPadding(ui.dp(20),ui.dp(24),ui.dp(20),ui.dp(24));
        body.addView(empty,new FrameLayout.LayoutParams(-1,-1));grid.setEmptyView(empty);
        addView(body,new LinearLayout.LayoutParams(-1,0,1f));
        ui.gap(this,6);
        pager=ui.row();
        prev=ui.button("Previous",0,()->changePage(-1));ui.half(pager,prev,true);
        pageLabel=ui.text("",13,Ui.MUTED,true);pageLabel.setGravity(Gravity.CENTER);ui.half(pager,pageLabel,true);
        next=ui.button("Next",0,()->changePage(1));ui.half(pager,next,false);
        ui.full(this,pager);
        selectionBar=ui.column();
        ui.line(selectionBar);ui.gap(selectionBar,4);
        LinearLayout bottom=ui.row();
        selection=ui.text("0 selected",14,Ui.INK,true);ui.half(bottom,selection,true);
        selectPage=ui.button("Select page",0,()->togglePage());ui.half(bottom,selectPage,false);
        ui.full(selectionBar,bottom);
        LinearLayout selectionActions=ui.row();
        download=ui.button("Download selected",1,()->downloadSelection());ui.half(selectionActions,download,true);
        deleteSelected=ui.button("Delete selected",2,this::deleteSelection);ui.half(selectionActions,deleteSelected,false);
        ui.full(selectionBar,selectionActions);ui.full(this,selectionBar);
        deleteAll=ui.button("Delete all media",2,this::confirmDeleteAll);ui.full(this,deleteAll);
        stop=ui.button("Cancel transfer",2,()->activity.startService(new Intent(activity,CaptureService.class).setAction("STOP")));
        stop.setVisibility(GONE);ui.full(this,stop);
        openLast=ui.button("Open last saved file",0,()->open(FileTransfers.lastSavedUri,FileTransfers.lastSavedMime));
        openLast.setVisibility(GONE);ui.full(this,openLast);
        if(Build.VERSION.SDK_INT<29)ui.full(this,ui.text("Downloads require Android 10 or later.",12,Ui.MUTED,false));
        refresh(false);
    }
    private boolean isBusy(){return activity.galleryBusy();}
    boolean requestPending(){return activity.fileRequestPending();}
    private boolean thumbnailBusy(){return activity.thumbnailsLoading();}
    private boolean supported(){return true;}
    private int pages(){return Math.max(1,(items.size()+PAGE_SIZE-1)/PAGE_SIZE);}
    private void updatePage(){
        page=Math.min(page,pages()-1);
        int start=page*PAGE_SIZE,end=Math.min(items.size(),start+PAGE_SIZE);
        shown=new ArrayList<>(items.subList(start,end));
        pageLabel.setText((page+1)+" / "+pages());adapter.notifyDataSetChanged();
        grid.setSelection(0);
    }
    private void changePage(int delta){
        if(isBusy())return;
        activity.cancelThumbnails();
        page=Math.max(0,Math.min(pages()-1,page+delta));updatePage();
    }
    void refresh(boolean onScreen){
        visible=onScreen;
        if(revision!=FileTransfers.revision){
            revision=FileTransfers.revision;loaded=FileTransfers.loaded;currentFolder=FileTransfers.folder;
            items=FileTransfers.entries;selected.clear();selecting=false;page=0;triedPages.clear();updatePage();
            path.setText("SD card"+(currentFolder.isEmpty()?"":" / "+PtpMediaAccess.label(currentFolder)));
            empty.setText(loaded?(currentFolder.isEmpty()?"No media folders found.":"No photos or videos in this folder."):"No photos loaded.\nTap Refresh.");
        }
        // Update only the visible cells. Rebinding the entire grid on each thumbnail
        // invalidates touch targets and can interrupt scrolling.
        if(thumbRevision!=FileTransfers.thumbnailRevision){
            thumbRevision=FileTransfers.thumbnailRevision;refreshVisibleThumbnails();
        }
        // Recompute only visible labels, without rebinding images or accessing the camera.
        long second=System.currentTimeMillis()/1000;
        if(onScreen&&second!=ageUpdated){ageUpdated=second;refreshVisibleAges();}
        boolean busy=isBusy(),ourAction=CaptureService.running&&CaptureService.isFileAction(CaptureService.mode)&&!thumbnailBusy();
        String waiting=activity.pendingFileAction();
        boolean waitingForUserAction=!waiting.isEmpty()&&!CameraOperationPolicy.thumbnail(waiting);
        String message=loaded?items.size()+(currentFolder.isEmpty()?" folders":" files")+
            (selecting?" · Tap to select":" · Tap a photo to preview"):"Load photos from the camera.";
        if(waitingForUserAction)message=FileTransfers.deleting(waiting)?"Preparing deletion…":"PREVIEW_FILE".equals(waiting)?"Opening photo…":"DOWNLOAD_FILES".equals(waiting)?"Preparing download…":"Reading folder…";
        else if(ourAction)message=FileTransfers.status;
        else if(thumbnailBusy())message+=" · Loading previews";
        else if(busy)message="Camera is busy";
        else if(!FileTransfers.error.isEmpty()||FileTransfers.deleting(FileTransfers.lastAction)||"DOWNLOAD_FILES".equals(FileTransfers.lastAction)||("LIST_FILES".equals(FileTransfers.lastAction)&&!loaded))message=FileTransfers.status;

        detail.setText(message);
        error.setText(FileTransfers.error);error.setVisibility(supported()&&!FileTransfers.error.isEmpty()?VISIBLE:GONE);
        refresh.setText(loaded?"Refresh":"Load files");refresh.setEnabled(supported()&&!busy);
        deleteAll.setVisibility(activity.cameraModel()==CameraModel.YI&&!selecting?VISIBLE:GONE);
        deleteAll.setEnabled(!busy&&loaded&&!FileTransfers.source.isEmpty());
        up.setVisibility(currentFolder.isEmpty()?GONE:VISIBLE);up.setEnabled(supported()&&!busy);
        selectMode.setVisibility(currentFolder.isEmpty()?GONE:VISIBLE);
        selectMode.setText(selecting?"Cancel":"Select");selectMode.setEnabled(supported()&&!busy);
        pager.setVisibility(pages()>1?VISIBLE:GONE);prev.setEnabled(!busy&&page>0);next.setEnabled(!busy&&page+1<pages());
        // Grid stays scrollable, even while a transfer is active. The click handler
        // guards requests that need the single camera connection.
        stop.setVisibility(ourAction&&!"PREVIEW_FILE".equals(CaptureService.mode)?VISIBLE:GONE);
        stop.setEnabled(!CaptureService.stopping);
        stop.setText(CaptureService.stopping?"Cancelling…":FileTransfers.deleting(CaptureService.mode)?"Stop deleting":"Cancel transfer");
        progress.setVisibility(ourAction&&FileTransfers.total>0&&!"PREVIEW_FILE".equals(CaptureService.mode)?VISIBLE:GONE);
        long total=FileTransfers.total,bytes=FileTransfers.bytes;
        if(total>0&&ourAction&&!"PREVIEW_FILE".equals(CaptureService.mode)){
            progress.setProgress((int)Math.min(1000,1000.0*bytes/total));
            detail.setText(FileTransfers.status+"\n"+FileTransfers.sizeLabel(bytes)+" / "+FileTransfers.sizeLabel(total));
        }
        openLast.setVisibility(!selecting&&FileTransfers.lastSavedUri!=null?VISIBLE:GONE);openLast.setEnabled(true);
        updateSelection();
        updatePreview();
        if(finished!=FileTransfers.finished){
            finished=FileTransfers.finished;
            // Do not open a dialog for a preview that was dismissed or belongs to
            // an earlier screen/request. A completion is consumed only by its owner.
            FileTransfers.preview=null;FileTransfers.previewEntry=null;
        }
        if(onScreen&&supported()&&!busy&&!thumbnailBusy()&&!requestPending()&&
           (photoDialog==null||!photoDialog.isShowing())&&loaded&&!currentFolder.isEmpty()&&!triedPages.contains(page)){
            List<CameraMedia.Entry> choice=new ArrayList<>();
            for(CameraMedia.Entry e:shown)if(e.photo()&&FileTransfers.thumbnail(e)==null)choice.add(e);
            triedPages.add(page);
            if(!choice.isEmpty())transfer(choice,"THUMBNAILS",newToken());
        }
    }
    private void refreshVisibleThumbnails(){
        int first=grid.getFirstVisiblePosition();
        for(int i=0;i<grid.getChildCount();i++){
            int position=first+i;
            Object tag=grid.getChildAt(i).getTag();
            if(position<shown.size()&&tag instanceof Holder){
                Holder h=(Holder)tag;CameraMedia.Entry entry=shown.get(position);
                if(entry.key().equals(h.key))bindThumbnail(h,entry);
            }
        }
    }
    private String mediaAge(CameraMedia.Entry entry){
        return MediaAge.label(entry.date,Instant.now(),ZoneId.systemDefault());
    }
    private void setAge(Holder h,CameraMedia.Entry entry){
        h.age.setVisibility(entry.directory?GONE:VISIBLE);
        if(!entry.directory){String age=mediaAge(entry);if(!age.contentEquals(h.age.getText()))h.age.setText(age);}
    }
    private void refreshVisibleAges(){
        int first=grid.getFirstVisiblePosition();
        for(int i=0;i<grid.getChildCount();i++){
            int position=first+i;Object tag=grid.getChildAt(i).getTag();
            if(position<shown.size()&&tag instanceof Holder){
                Holder h=(Holder)tag;CameraMedia.Entry e=shown.get(position);
                if(e.key().equals(h.key))setAge(h,e);
            }
        }
        if(previewAge!=null&&previewTarget!=null){String age=mediaAge(previewTarget);if(!age.contentEquals(previewAge.getText()))previewAge.setText(age);}
    }
    private void bindThumbnail(Holder h,CameraMedia.Entry entry){
        Bitmap image=entry.photo()?FileTransfers.thumbnail(entry):null;
        h.image.setImageBitmap(image);h.image.setVisibility(image!=null?VISIBLE:GONE);
        h.placeholder.setText(entry.directory?"Folder":entry.photo()?"Preview":"Video");
        h.placeholder.setVisibility(image==null?VISIBLE:GONE);
    }
    private static long newToken(){return SystemClock.elapsedRealtimeNanos();}
    private void toggleSelectionMode(){
        selecting=!selecting;
        if(!selecting)selected.clear();
        adapter.notifyDataSetChanged();updateSelection();
    }
    private void updateSelection(){
        boolean media=!currentFolder.isEmpty(),busy=isBusy();
        int n=selected.size();long bytes=0;
        for(CameraMedia.Entry e:items)if(selected.contains(e.key())&&e.bytes>0)bytes+=e.bytes;
        selection.setText(n+" selected"+(n>0?"\n"+FileTransfers.sizeLabel(bytes):""));
        selectionBar.setVisibility(media&&selecting?VISIBLE:GONE);
        selectPage.setEnabled(!busy&&media&&!shown.isEmpty());
        boolean all=!shown.isEmpty();
        for(CameraMedia.Entry e:shown)if(!selected.contains(e.key())){all=false;break;}
        selectPage.setText(all?"Clear page":"Select page");
        download.setEnabled(supported()&&!busy&&n>0&&Build.VERSION.SDK_INT>=29);
        download.setText(n==0?"Download selected":"Download "+n);
        deleteSelected.setVisibility(activity.cameraModel()==CameraModel.YI?VISIBLE:GONE);
        deleteSelected.setEnabled(!busy&&n>0&&loaded);
        deleteSelected.setText(n==0?"Delete selected":"Delete "+n);
        deleteAll.setVisibility(activity.cameraModel()==CameraModel.YI&&!selecting?VISIBLE:GONE);
    }
    private void toggle(CameraMedia.Entry e){
        if(e.directory)return;
        if(!selected.remove(e.key())){
            if(selected.size()<1000)selected.add(e.key());
            else Toast.makeText(activity,"Select up to 1000 files per transfer",Toast.LENGTH_SHORT).show();
        }
        adapter.notifyDataSetChanged();updateSelection();
    }
    private void togglePage(){
        boolean all=!shown.isEmpty();
        for(CameraMedia.Entry e:shown)if(!selected.contains(e.key())){all=false;break;}
        for(CameraMedia.Entry e:shown)if(!e.directory){if(all)selected.remove(e.key());else if(selected.size()<1000)selected.add(e.key());}
        adapter.notifyDataSetChanged();updateSelection();
    }
    private void selectForDownload(CameraMedia.Entry e){
        selecting=true;if(!selected.contains(e.key()))toggle(e);else{adapter.notifyDataSetChanged();updateSelection();}
    }
    void opened(){if(supported()&&!isBusy())load(loaded?currentFolder:"",!loaded);}
    void closed(){
        visible=false;activity.cancelThumbnails();
        if(photoDialog!=null)photoDialog.dismiss();
    }
    private void load(String folder,boolean newest){
        if(isBusy()||!supported())return;
        try{
            Intent i=requests.make("LIST_FILES").putExtra("folder",folder).putExtra("latest_folder",newest);
            launch(i,newToken());
        }catch(Exception e){alert(e.getMessage());}
    }
    private boolean launch(Intent i,long token){
        return activity.requestFileAction(i.putExtra("request_token",token));
    }
    private void downloadSelection(){
        List<CameraMedia.Entry> choice=new ArrayList<>();
        for(CameraMedia.Entry e:items)if(!e.directory&&selected.contains(e.key()))choice.add(e);
        if(choice.isEmpty())return;
        long bytes=0;for(CameraMedia.Entry e:choice)if(e.bytes>0)bytes+=e.bytes;
        new AlertDialog.Builder(activity).setTitle("Download "+choice.size()+(choice.size()==1?" file?":" files?"))
            .setMessage(FileTransfers.sizeLabel(bytes)+" will be copied to Pictures or Movies / Action Camera. Originals stay on the camera.")
            .setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->transfer(choice,"DOWNLOAD_FILES",newToken())).show();
    }
    private void deleteSelection(){
        if(isBusy()||activity.cameraModel()!=CameraModel.YI)return;
        List<CameraMedia.Entry> choice=new ArrayList<>();
        for(CameraMedia.Entry e:items)if(!e.directory&&selected.contains(e.key()))choice.add(e);
        if(choice.isEmpty())return;
        final String source=FileTransfers.source;final long rev=FileTransfers.revision;
        new AlertDialog.Builder(activity).setTitle("Permanently delete "+choice.size()+" selected files?")
            .setMessage("Deletes originals from the camera SD card. Copies on the phone and capture programs stay unchanged. Stop capture first.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{
                if(rev!=FileTransfers.revision||!source.equals(FileTransfers.source)){alert("File list changed. Refresh first.");return;}
                transfer(choice,"DELETE_FILES",newToken());
            }).show();
    }
    private void confirmDeleteAll(){
        if(isBusy()||activity.cameraModel()!=CameraModel.YI||!loaded||FileTransfers.source.isEmpty())return;
        final String source=FileTransfers.source;
        new AlertDialog.Builder(activity).setTitle("Permanently delete all photos and videos?")
            .setMessage("Deletes all recognized media across SD card folders, not just this page. Does not format the card or remove the startup program. Stop capture first. New captures may create more files.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete all media",(d,w)->{
                if(isBusy()||!source.equals(FileTransfers.source)||activity.cameraModel()!=CameraModel.YI){alert("Camera changed. Refresh first.");return;}
                try{
                    if(!launch(requests.make("DELETE_ALL").putExtra("expected_source",source).putExtra("folder",""),newToken()))alert("Wait for the camera operation.");
                }catch(Exception e){alert(e.getMessage());}
            }).show();
    }
    private void showVideo(CameraMedia.Entry e){
        new AlertDialog.Builder(activity).setTitle(e.name)
            .setMessage("Video · "+FileTransfers.sizeLabel(e.bytes)+"\n"+mediaAge(e)+"\n"+e.date+"\n\nVideo preview is unavailable. Select it to download and play on the phone.")
            .setNegativeButton("Close",null).setPositiveButton("Select",(d,w)->selectForDownload(e)).show();
    }
    private boolean transfer(List<CameraMedia.Entry> choice,String action,long token){
        if(isBusy()||choice.isEmpty()||!supported())return false;
        boolean thumb="THUMBNAILS".equals(action),preview="PREVIEW_FILE".equals(action);
        if(!thumb&&!preview&&!FileTransfers.deleting(action)&&Build.VERSION.SDK_INT<29){alert("Downloads require Android 10 or later.");return false;}
        try{
            Intent i=requests.make(action);
            if(FileTransfers.source.isEmpty())throw new IllegalArgumentException("Refresh files first.");
            i.putExtra("expected_source",FileTransfers.source);
            String[] names=new String[choice.size()],dates=new String[choice.size()];
            long[] sizes=new long[choice.size()],handles=new long[choice.size()];
            for(int j=0;j<choice.size();j++){
                CameraMedia.Entry e=choice.get(j);names[j]=e.name;dates[j]=e.date;sizes[j]=e.bytes;handles[j]=e.handle;
                if(e.bytes<=0&&!thumb)throw new IllegalArgumentException("Unknown file size: "+e.name);
            }
            i.putExtra("folder",choice.get(0).folder).putExtra("names",names).putExtra("sizes",sizes).putExtra("dates",dates).putExtra("handles",handles);
            boolean accepted=launch(i,token);
            if(!accepted&&!thumb&&!preview)alert("Wait for the current camera operation.");
            return accepted;
        }catch(Exception e){if(!thumb&&!preview)alert(e.getMessage());return false;}
    }
    private void openPreview(CameraMedia.Entry entry){
        if(photoDialog!=null)return;
        long token=newToken();previewToken=token;previewTarget=entry;previewSource=FileTransfers.source;
        showPhoto(entry,FileTransfers.thumbnail(entry));
        if(!transfer(Collections.singletonList(entry),"PREVIEW_FILE",token)){
            previewStatus.setText("Preview unavailable. Close and try again.");
        }
    }
    private void updatePreview(){
        if(photoDialog==null||previewTarget==null||previewToken==0)return;
        if(!previewSource.equals(FileTransfers.source)){
            previewStatus.setText("Camera or folder changed");return;
        }
        if(FileTransfers.completedToken==previewToken){
            Bitmap image=FileTransfers.preview;
            CameraMedia.Entry result=FileTransfers.previewEntry;
            if(image!=null&&result!=null&&previewTarget.sameFile(result)){
                previewImage.setImageBitmap(image);
                previewStatus.setText("Preview only · Not saved to phone");
            }else if(!FileTransfers.error.isEmpty())previewStatus.setText(FileTransfers.error);
            else if(!"Preview only · Not saved to phone".contentEquals(previewStatus.getText()))
                previewStatus.setText("Preview unavailable");
            return;
        }
        if(activity.requestWaiting(previewToken)){
            previewStatus.setText("Waiting for camera…");return;
        }
        if(CaptureService.running&&CaptureService.requestToken==previewToken){
            String progressText=FileTransfers.total>0?FileTransfers.sizeLabel(FileTransfers.bytes)+" / "+FileTransfers.sizeLabel(FileTransfers.total):"Connecting…";
            previewStatus.setText("Loading preview · "+progressText);
        }
    }
    private void showPhoto(CameraMedia.Entry entry,Bitmap image){
        LinearLayout layout=ui.column();layout.setPadding(ui.dp(12),0,ui.dp(12),ui.dp(8));
        ImageView view=new ImageView(activity);view.setImageBitmap(image);previewImage=view;
        view.setContentDescription("Preview of "+entry.name);view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int height=Math.min(ui.dp(460),activity.getResources().getDisplayMetrics().heightPixels*5/9);
        layout.addView(view,new LinearLayout.LayoutParams(-1,height));
        ui.full(layout,ui.text(FileTransfers.sizeLabel(entry.bytes)+(entry.date.isEmpty()?"":"  "+entry.date),13,Ui.MUTED,false));
        previewAge=ui.text(mediaAge(entry),14,Ui.INK,true);ui.full(layout,previewAge);
        previewStatus=ui.text(image==null?"Loading preview…":"Loading full preview…",13,Ui.MUTED,false);
        ui.full(layout,previewStatus);
        photoDialog=new AlertDialog.Builder(activity).setTitle(entry.name).setView(layout).setNegativeButton("Close",null)
            .setPositiveButton("Select",(a,b)->selectForDownload(entry)).create();
        photoDialog.setOnDismissListener(d->{
            long token=previewToken;previewToken=0;previewTarget=null;previewImage=null;previewStatus=null;previewAge=null;
            photoDialog=null;activity.cancelFileRequest(token);
        });photoDialog.show();
    }
    private void open(Uri uri,String mime){
        if(uri==null)return;
        try{activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
        catch(Exception e){alert("File saved. Open it from Pictures or Movies / Action Camera.");}
    }
    private void alert(String message){
        new AlertDialog.Builder(activity).setTitle("Camera files").setMessage(message==null?"File operation failed":message)
            .setPositiveButton("OK",null).show();
    }
    private final class FilesAdapter extends BaseAdapter {
        public int getCount(){return shown.size();}
        public CameraMedia.Entry getItem(int i){return shown.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int pos,View recycled,android.view.ViewGroup parent){
            Holder h;
            if(recycled==null){
                LinearLayout tile=ui.column();tile.setPadding(ui.dp(6),ui.dp(6),ui.dp(6),ui.dp(6));
                FrameLayout frame=new FrameLayout(activity);frame.setBackground(ui.shape(Ui.FIELD,8));
                TextView placeholder=ui.text("",13,Ui.MUTED,true);placeholder.setGravity(Gravity.CENTER);
                frame.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));
                ImageView image=new ImageView(activity);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                frame.addView(image,new FrameLayout.LayoutParams(-1,-1));
                TextView mark=ui.text("✓",18,Ui.ON_ACCENT,true);mark.setGravity(Gravity.CENTER);
                mark.setBackground(ui.shape(Ui.ACCENT,18));
                FrameLayout.LayoutParams mp=new FrameLayout.LayoutParams(ui.dp(32),ui.dp(32),Gravity.TOP|Gravity.RIGHT);
                mp.setMargins(0,ui.dp(4),ui.dp(4),0);frame.addView(mark,mp);
                tile.addView(frame,new LinearLayout.LayoutParams(-1,ui.dp(104)));
                ui.gap(tile,5);
                TextView name=ui.text("",13,Ui.INK,true),meta=ui.text("",12,Ui.MUTED,false);
                name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                TextView age=ui.text("",13,Ui.INK,true);
                ui.full(tile,age);ui.full(tile,name);ui.full(tile,meta);
                h=new Holder(tile,name,meta,age,placeholder,mark,image);tile.setTag(h);recycled=tile;
            }else h=(Holder)recycled.getTag();
            CameraMedia.Entry e=getItem(pos);
            boolean checked=selected.contains(e.key());
            h.tile.setBackground(ui.outline(Ui.SURFACE,10,checked?Ui.ACCENT:Ui.LINE));
            h.name.setText(e.label);h.meta.setText(e.directory?"Folder":FileTransfers.sizeLabel(e.bytes));
            h.key=e.key();setAge(h,e);bindThumbnail(h,e);
            h.mark.setVisibility(selecting&&checked?VISIBLE:GONE);
            h.tile.setContentDescription(e.name+(e.directory?", folder":selecting?(checked?", selected":", not selected"):e.photo()?", preview photo":", video"));
            return recycled;
        }
    }
    private static final class Holder{
        String key="";
        final LinearLayout tile;final TextView name,meta,age,placeholder,mark;final ImageView image;
        Holder(LinearLayout tile,TextView name,TextView meta,TextView age,TextView placeholder,TextView mark,ImageView image){
            this.tile=tile;this.name=name;this.meta=meta;this.age=age;this.placeholder=placeholder;this.mark=mark;this.image=image;
        }
    }
}
