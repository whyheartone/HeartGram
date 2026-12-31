"""Run production grid mapping and theme fallback code without an Android device."""
import re

from test_hg4_websupport import JAVA, run_java


UI = JAVA / "org/telegram/ui"


def section(source, start, end):
    offset = source.index(start)
    return source[offset:source.index(end, offset)]


def test_gallery_indices_and_deselection(tmp_path):
    source = (UI / "Components/ChatAttachAlertPhotoLayout.java").read_text("utf8")
    adapter = source[source.index("private class PhotoAttachAdapter extends"):]
    grid = section(adapter, "private int gridPositionOf(", "private void bindCellOutline(")
    index = section(adapter, "int photoIndexOf(", "private MediaController.PhotoEntry getPhoto(")
    count = section(adapter, "public int getItemCount()", "public void notifyDataSetChanged()")
    empty_state = section(adapter, "private void updateEmptyState()", "@Override")
    assert "adapter.updateEmptyState();" in section(source, "public void onInit(", "public boolean canScheduleMessages(")
    update = section(source, "private void refreshPhotoSelection(RecyclerListView", "private MediaController.PhotoEntry getPhotoEntryAtPosition")
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class Gallery {
        Gallery adapter = this, parentAlert = this, galleryAlbumEntry = this, selectedAlbumEntry = this;
        int[] items = new int[13];
        int photosStartRow, photosEndRow, itemsCount, itemsPerRow;
        boolean noCameraPermissions, noGalleryPermissions, hasCameraSpaceRow, hasCamera, hidden;
        boolean needCamera=true, mediaEnabled=true, showAvatarConstructor, allowOrder=true;
        int VIEW_TYPE_EMPTY=7, VIEW_TYPE_AVATAR_CONSTRUCTOR=4, VIEW_TYPE_CAMERA_PERMISSION_BUTTON=8, VIEW_TYPE_CELL_PERMISSION=3;
        ArrayList<Integer> cameraPhotos=new ArrayList<>(), selectedPhotosOrder=new ArrayList<>();
        Map<Integer,Object> selectedPhotos=new HashMap<>();
        boolean showCameraTile(){return !hidden || noCameraPermissions;}
        static class MediaController {
            static class PhotoEntry {
                int imageId=42;
                boolean hasSpoiler;
                boolean isHighQuality(){return false;}
            }
        }
        static class PhotoAttachPhotoCell {
            Object tag; int number=-2;
            MediaController.PhotoEntry entry;
            Object getTag(){return tag;}
            MediaController.PhotoEntry getPhotoEntry(){return entry;}
            void setNum(int n){number=n;}
            void setChecked(int n,boolean b,boolean a){number=n;}
            void setHighQuality(boolean b){}
            void setHasSpoiler(boolean b){}
        }
        static class RecyclerListView extends ArrayList<Object> {
            int getChildCount(){return size();}
            Object getChildAt(int i){return get(i);}
        }
        Gallery progressView=this;
        static class View { static int VISIBLE=0, INVISIBLE=4; }
        int visibility;
        void setVisibility(int value){visibility=value;}
    """ + grid + index + count.replace("@Override", "") + empty_state + update + """
        void verify() {
            for(int flags=0;flags<64;flags++) for(itemsPerRow=2;itemsPerRow<=6;itemsPerRow++) for(int size=0;size<=13;size++){
                cameraPhotos.clear();
                if((flags&32)!=0) cameraPhotos.add(42);
                hidden=(flags&1)!=0;
                showAvatarConstructor=(flags&2)!=0;
                noCameraPermissions=(flags&4)!=0;
                selectedAlbumEntry=(flags&8)!=0 ? new Gallery() : this;
                selectedAlbumEntry.items=new int[size];
                needCamera=(flags&16)!=0;
                int total=getItemCount(), seen=0;
                updateEmptyState();
                if((visibility==View.VISIBLE)!=(total==1)) throw new AssertionError("gallery overlay");
                for(int pos=0;pos<total;pos++){
                    if(getItemViewType(pos)!=0){
                        if(photoIndexOf(pos)!=-1) throw new AssertionError("non-photo "+pos);
                        continue;
                    }
                    if(photoIndexOf(pos)!=seen || gridPositionOf(seen)!=pos) throw new AssertionError(flags+" / "+pos);
                    seen++;
                }
                if(seen!=size+cameraPhotos.size() || photoIndexOf(-1)!=-1)
                    throw new AssertionError("flags="+flags+", columns="+itemsPerRow+", size="+size+", seen="+seen);
            }
            noGalleryPermissions=true;
            mediaEnabled=false;
            updateEmptyState();
            if(visibility!=View.VISIBLE) throw new AssertionError("restricted");
            mediaEnabled=true;
            updateEmptyState();
            if(visibility!=View.INVISIBLE) throw new AssertionError("permission");
            if(getItemCount()!=2 || photoIndexOf(0)!=-1) throw new AssertionError();
            RecyclerListView list=new RecyclerListView();
            PhotoAttachPhotoCell empty=new PhotoAttachPhotoCell(), valid=new PhotoAttachPhotoCell();
            list.add(empty); list.add(valid);
            valid.tag=2; valid.entry=new MediaController.PhotoEntry();
            selectedPhotosOrder.add(42);
            refreshPhotoSelection(list,false);
            if(empty.number!=-2 || valid.number!=0) throw new AssertionError();
            selectedPhotosOrder.clear();
            refreshPhotoSelection(list,false);
            if(valid.number!=-1) throw new AssertionError();
        }
        public static void main(String[] args){new Gallery().verify();}
    }
    """, "Gallery")


def test_hidden_camera_is_only_opened_on_demand(tmp_path):
    source = (UI / "Components/ChatAttachAlertPhotoLayout.java").read_text("utf8")
    tile = section(source, "private boolean hasLiveCameraTile()", "private RecyclerListView cameraPhotoRecyclerView;")
    preview = section(source, "private void showCameraIfNeeded()", "boolean cameraExpanded;")
    shortcut = section(source, "public void onOpenAnimationEnd()", "@Override")
    finish = section(source, "private void finishCameraClose()", "public void closeCamera(boolean animated)")
    hide = section(source, "public void hideCamera(boolean async)", "private void saveLastCameraBitmap()")
    run_java(tmp_path, [], {}, """
    class CameraLifecycle {
        static class View { static int SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN=4; }
        static class NekoConfig {
            static NekoConfig disableInstantCamera=new NekoConfig();
            boolean disabled;
            boolean Bool(){return disabled;}
        }
        static class CameraViewInternal {
            int fps, visibility;
            boolean destroyed;
            void setSystemUiVisibility(int flags){}
            void setVisibility(int value){visibility=value;}
            void setFpsLimit(int value){fps=value;}
            void setDelegate(Object delegate){}
            void destroy(boolean async, Runnable beforeDestroyRunnable){destroyed=true;}
        }
        static class ChatActivity {}
        static class AndroidUtilities {
            static void runOnUIThread(Runnable r, int delay){r.run();}
        }
        final int INVISIBLE=4;
        CameraLifecycle parentAlert=this, cameraViewItemDecoration=this, cameraInitAnimation;
        CameraViewInternal cameraView;
        Runnable afterCameraInitRunnable;
        Object baseFragment=new ChatActivity();
        boolean noCameraPermissions, hidden, cameraOpened, openCameraOnShow, canSaveCameraPreview, ready=true;
        int opens, saves, decodes;
        boolean showCameraTile(){return !hidden || noCameraPermissions;}
        void onCameraStateChanged(){}
        void end(){cameraInitAnimation=null;}
        void cancel(){end();}
        CameraLifecycle getContainer(){return this;}
        void removeView(CameraViewInternal view){}
        void updateBitmap(){decodes++;}
        void releaseCameraGlassFrames(){}
        void saveLastCameraBitmap(){saves++;}
        void showCamera(){if(cameraView==null) cameraView=new CameraViewInternal();}
        void checkCamera(boolean request){
            if(openCameraOnShow && !request) throw new AssertionError("shortcut needs camera discovery");
            if(ready && !cameraOpened) showCameraIfNeeded();
        }
        void openCamera(boolean animated){
            if(cameraView==null || cameraInitAnimation!=null) throw new AssertionError("camera not ready");
            cameraOpened=true;
            opens++;
        }
    """ + tile + preview + shortcut + finish + hide + """
        void verify(boolean delayed) {
            onOpenAnimationEnd();
            checkCamera(false);
            boolean live=!hidden && !NekoConfig.disableInstantCamera.Bool();
            if ((cameraView!=null)!=live || opens!=0) throw new AssertionError("idle preview");
            ready=!delayed;
            if(delayed) hideCamera(true);
            else if(live) cameraInitAnimation=this;
            openCameraOnShow();
            onOpenAnimationEnd();
            if(delayed){
                if(cameraView!=null || opens!=0) throw new AssertionError("premature open");
                ready=true;
                checkCamera(false);
            }
            if(!cameraOpened || opens!=1 || afterCameraInitRunnable!=null) throw new AssertionError("shortcut");
            CameraViewInternal opened=cameraView;
            finishCameraClose();
            if(cameraOpened || (cameraView!=null)!=live) throw new AssertionError("close");
            if(live){
                if(opened.destroyed || opened.fps!=30) throw new AssertionError("visible tile");
            } else {
                if(!opened.destroyed || opened.visibility!=INVISIBLE || saves!=0 || decodes!=0)
                    throw new AssertionError("hidden camera retained");
                checkCamera(false);
                if(cameraView!=null) throw new AssertionError("hidden camera restarted");
            }
        }
        public static void main(String[] args) {
            for(int flags=0;flags<8;flags++){
                CameraLifecycle row=new CameraLifecycle();
                row.hidden=(flags&1)!=0;
                NekoConfig.disableInstantCamera.disabled=(flags&2)!=0;
                row.verify((flags&4)!=0);
            }
            CameraLifecycle row=new CameraLifecycle();
            row.hidden=true;
            row.ready=false;
            row.openCameraOnShow();
            row.onOpenAnimationEnd();
            row.hideCamera(true);
            row.ready=true;
            row.checkCamera(false);
            if(row.opens!=0 || row.cameraView!=null) throw new AssertionError("opened after dismissal");
        }
    }
    """, "CameraLifecycle")


def test_dialog_media_rebind_and_album_order(tmp_path):
    source = (UI / "Cells/DialogCell.java").read_text("utf8")
    messages = (JAVA / "org/telegram/messenger/MessagesController.java").read_text("utf8")
    same_album = section(messages, "public static boolean samePreviewAlbum(", "    private static void isolateTopMedia(")
    preview = section(source, "private static MessageObject dialogTopMessage(", "private boolean dialogPreviewChanged(")
    album = section(source, "private static boolean hasPreviewText(", "public void updateMessageThumbs()")
    assert source.count("CharSequence msgText = dialogPreviewText(message);") == 2
    append = section(source, "private void appendThumbnail(", "private void setThumb(int index, MessageObject")
    controller = (JAVA / "org/telegram/messenger/MediaDataController.java").read_text("utf8")
    calc_hash = section(controller, "public static long calcHash(long hash, long id)", "public void markFeaturedStickersAsRead(")
    assert "MediaDataController.calcHash(hash, lastCheckedPreviewHash)" in source
    assert "Collections.sort(groupMessages," not in source
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class DialogPreview {
        static class MessagesController { """ + same_album + """ }
        static class MediaDataController { """ + calc_hash + """ }
        static class AyuFilter {static boolean isFiltered(MessageObject item,Object group){return item.hidden;}}
        static class TextUtils {static boolean isEmpty(String s){return s==null || s.isEmpty();}}
        static class R {
            static class string {static final int AttachPhoto=1, AttachVideo=2, AttachAudio=3, AttachRound=4;}
        }
        static class ApplicationLoader {
            static final ApplicationLoader applicationContext=new ApplicationLoader();
            String getString(int resource){return resource==R.string.AttachPhoto ? "Photo" : "Video";}
        }
        static class TLRPC {
            static class MessageMedia {int ttl_seconds; boolean spoiler; Media webpage; String type;}
            static class TL_messageMediaPhoto extends Media {}
            static class TL_messageMediaDocument extends Media {}
        }
        static class Media extends TLRPC.MessageMedia {}
        static class MessageObject {
            MessageObject messageOwner=this;
            int id, type, date, edit_date, send_state;
            long group=8, grouped_id;
            Media media=new Media();
            boolean hidden;
            String messageText, title, caption="";
            Object action;
            CharSequence getMediaTitle(TLRPC.MessageMedia media){return title;}
            boolean isVoice(){return false;}
            Object photoThumbsObject;
            ArrayList<Integer> photoThumbs=new ArrayList<>();
            MessageObject(int id){this.id=id;}
            int getId(){return id;}
            long getGroupIdForUse(){return group;}
            boolean hasSavedTranscription(){return false;}
            boolean needDrawBluredPreview(){return media.ttl_seconds!=0;}
            boolean isPhoto(){return type==0;}
            boolean isVideo(){return type==1;}
            boolean isRoundVideo(){return false;}
            boolean isNewGif(){return false;}
            boolean isStoryMedia(){return false;}
            boolean isWebpage(){return false;}
        }
        MessageObject message;
        ArrayList<MessageObject> groupMessages;
        int thumbsCount;
        MessageObject[] slots=new MessageObject[3];
        void setThumb(int slot, MessageObject item) {
            if(item.photoThumbs.isEmpty())return;
            slots[slot]=item;
            thumbsCount++;
        }
    """ + preview + album + append + """
        void verify(){
            MessageObject old=new MessageObject(31), first=new MessageObject(-3), last=new MessageObject(-4);
            old.group=0;
            old.caption="previous text";
            first.caption="album";
            last.type=1;
            ArrayList<MessageObject> raw=new ArrayList<>(List.of(old,first,last));
            message=dialogTopMessage(raw,-4);
            groupMessages=dialogAlbum(raw,message);
            if(message!=last || getCaptionMessage()!=first || groupMessages.size()!=2)throw new AssertionError("top");
            if(dialogAlbum(raw,old)!=null)throw new AssertionError("unrelated album");
            long pending=dialogPreviewHash(raw,-4);
            last.id=33;
            if(pending==dialogPreviewHash(raw,-4))throw new AssertionError("local id changed before dialog");
            first.id=32;
            Collections.swap(raw,0,2);
            groupMessages=dialogAlbum(raw,message);
            if(!orderedThumbnails(groupMessages).equals(List.of(first,last)) || groupMessages.get(0)!=last
                    || raw.get(0)!=last)throw new AssertionError("shared order");
            // The chat may still have the temporary ID while history uses the server ID.
            first.group=42;
            first.grouped_id=last.grouped_id=42;
            if(!dialogAlbum(raw,last).equals(List.of(last,first)))throw new AssertionError("partial server album");
            long acknowledged=dialogPreviewHash(raw,33);
            last.photoThumbs.add(40);
            if(acknowledged==dialogPreviewHash(raw,33))throw new AssertionError("late thumbnail");
            appendThumbnail(first);
            appendThumbnail(last);
            if(thumbsCount!=1 || slots[0]!=last)throw new AssertionError("receiver gap");
            first.hidden=true;
            if(!dialogAlbum(raw,last).equals(List.of(last)))throw new AssertionError("hidden caption");
            last.media.ttl_seconds=10;
            appendThumbnail(last);
            if(thumbsCount!=1)throw new AssertionError("ttl thumbnail");
            long before=dialogPreviewHash(raw,33);
            raw.add(new MessageObject(29));
            if(before==dialogPreviewHash(raw,33))throw new AssertionError("album expanded");
            before=dialogPreviewHash(raw,33);
            raw.set(0,new MessageObject(33));
            if(before==dialogPreviewHash(raw,33))throw new AssertionError("replacement");
            groupMessages=null;
            message=new MessageObject(55);
            message.media=new TLRPC.TL_messageMediaPhoto();
            message.title="Фото";
            if(!"Фото".equals(dialogPreviewText(message)))throw new AssertionError("uncaptioned photo");
            message.caption="  ";
            message.messageText="";
            message.title=null;
            if(getCaptionMessage()!=null || !"Photo".equals(dialogPreviewText(message)))throw new AssertionError("empty title");
            message.type=1;
            message.media=new TLRPC.TL_messageMediaDocument();
            message.messageText=" "+(char)0x200B;
            message.title=" ";
            if(!"Video".equals(dialogPreviewText(message)))throw new AssertionError("empty language pack");
            message.caption="my caption";
            message.messageText="existing title";
            if(getCaptionMessage()!=message || dialogPreviewText(message)!=message.messageText)throw new AssertionError("caption lost");
            if(!"".equals(dialogPreviewText(null)))throw new AssertionError("filtered message");
        }
        public static void main(String[] args){new DialogPreview().verify();}
    }
    """, "DialogPreview")


def test_plain_palette_for_legacy_light_and_dark_themes(tmp_path):
    source = (UI / "ActionBar/Theme.java").read_text("utf8")
    body = section(source, "static void applyPlainChatDefaults(", "public static void refreshThemeColors()")
    keys = sorted(set(re.findall(r"\bkey_\w+", body)))
    constants = "".join(f"static final int {key}={i};" for i,key in enumerate(keys))
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class Palette {
        static class SparseIntArray extends HashMap<Integer,Integer>{
            int indexOfKey(int key){return containsKey(key)?1:-1;}
        }
        static class ThemeAccent {
            static int colorInTable(SparseIntArray a,int k){return a.getOrDefault(k,0);}
        }
        static class Color {static int WHITE=-1, BLACK=0xff000000;}
        // Greyscale fixtures. Only the opaque background is composited in these cases.
        static class ColorUtils {
            static int setAlphaComponent(int c,int a){return (c&0xffffff)|(a<<24);}
            static int compositeColors(int a,int b){return a;}
            static int blendARGB(int a,int b,float f){return b;}
            static double lum(int c){return Math.pow(((c&255)/255.0+.055)/1.055,2.4)+.05;}
            static double calculateContrast(int a,int b){return Math.max(lum(a),lum(b))/Math.min(lum(a),lum(b));}
        }
    """ + constants + body + """
        public static void main(String[] args) {
            for(int bg:new int[]{0xff222222,0xffffffff}) {
                int fg=bg==0xffffffff ? 0xff222222 : 0xffffffff;
                SparseIntArray t=new SparseIntArray();
                t.put(key_chat_compact_background,bg);
                t.put(key_chat_outBubble,fg);
                t.put(key_chat_messageTextIn,fg);
                t.put(key_chat_messageTextOut,bg);
                t.put(key_chat_compact_progress,0);
                applyPlainChatDefaults(t);
                if(t.get(key_chat_compact_fadeEdge)!=bg || (t.get(key_chat_compact_fadeMiddle)|0xff000000)!=bg
                    || t.get(key_chat_compact_outBackground)!=fg || t.get(key_chat_compact_actionText)!=fg
                    || t.get(key_chat_compact_outCheck)!=bg || t.get(key_chat_compact_progress)!=0) throw new AssertionError();
            }
        }
    }
    """, "Palette")
