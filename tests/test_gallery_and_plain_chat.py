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
    """ + grid + index + count.replace("@Override", "") + update + """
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
