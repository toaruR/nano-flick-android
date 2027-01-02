package jp.tenari.flick;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.*;

/** アプリ専用の領域に、縮小した盤面画像だけを保存する。 */
final class BoardPicture extends Drawable {
    static final int DEFAULT_OPACITY=60;
    static final String OPACITY="board.picture.opacity";
    private static final int MAX_EDGE=1280;
    private final Bitmap image;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src=new Rect();

    BoardPicture(Bitmap image) { this(image,KeyboardTheme.LIGHT.pictureVeil); }

    BoardPicture(Bitmap image,int veilColor) {
        this.image=image;
        veil.setColor(veilColor);
    }

    void setVeilColor(int color) {
        if (veil.getColor()==color) return;
        veil.setColor(color);
        invalidateSelf();
    }

    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(),"board-picture.png"));
    }

    static Bitmap load(Context context) {
        try (InputStream input=file(context).openRead()) {
            return BitmapFactory.decodeStream(input);
        } catch (IOException e) {
            return null;
        }
    }

    static void remove(Context context) { file(context).delete(); }

    static void save(Context context,Uri uri) throws IOException {
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        try (InputStream input=context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(input,null,bounds);
        }
        if (bounds.outWidth<=0 || bounds.outHeight<=0) throw new IOException("Invalid image");
        BitmapFactory.Options decode=new BitmapFactory.Options();
        decode.inPreferredConfig=Bitmap.Config.ARGB_8888;
        decode.inSampleSize=1;
        int edge=Math.max(bounds.outWidth,bounds.outHeight);
        while (edge/decode.inSampleSize>2*MAX_EDGE) decode.inSampleSize*=2;
        Bitmap image;
        try (InputStream input=context.getContentResolver().openInputStream(uri)) {
            image=BitmapFactory.decodeStream(input,null,decode);
        }
        if (image==null) throw new IOException("Image unavailable");
        try {
            int longest=Math.max(image.getWidth(),image.getHeight());
            if (longest>MAX_EDGE) {
                Bitmap scaled=Bitmap.createScaledBitmap(image,Math.max(1,image.getWidth()*MAX_EDGE/longest),
                        Math.max(1,image.getHeight()*MAX_EDGE/longest),true);
                image.recycle();
                image=scaled;
            }
            int orientation=1;
            try (InputStream input=context.getContentResolver().openInputStream(uri)) {
                if (input!=null) orientation=new ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
            } catch (IOException ignored) {
                // EXIF を持たない画像は、読み込んだ向きで表示する。
            }
            Matrix transform=orientation(orientation);
            if (!transform.isIdentity()) {
                Bitmap scaled=Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),transform,true);
                if (scaled!=image) image.recycle();
                image=scaled;
            }
            AtomicFile target=file(context);
            FileOutputStream output=null;
            try {
                output=target.startWrite();
                if (!image.compress(Bitmap.CompressFormat.PNG,100,output)) throw new IOException("Image save failed");
                target.finishWrite(output);
            } catch (IOException | RuntimeException e) {
                target.failWrite(output);
                throw e;
            }
        } finally {
            image.recycle();
        }
    }

    private static Matrix orientation(int value) {
        Matrix matrix=new Matrix();
        switch (value) {
            case 2: matrix.setScale(-1,1); break;
            case 3: matrix.setRotate(180); break;
            case 4: matrix.setScale(1,-1); break;
            case 5: matrix.setRotate(90); matrix.postScale(-1,1); break;
            case 6: matrix.setRotate(90); break;
            case 7: matrix.setRotate(-90); matrix.postScale(-1,1); break;
            case 8: matrix.setRotate(-90); break;
        }
        return matrix;
    }

    @Override protected void onBoundsChange(Rect bounds) {
        if (bounds.isEmpty()) return;
        float scale=Math.max((float)bounds.width()/image.getWidth(),(float)bounds.height()/image.getHeight());
        int width=Math.max(1,Math.round(bounds.width()/scale));
        int height=Math.max(1,Math.round(bounds.height()/scale));
        int left=(image.getWidth()-width)/2, top=(image.getHeight()-height)/2;
        src.set(left,top,left+width,top+height);
    }

    @Override public void draw(Canvas canvas) {
        canvas.drawBitmap(image,src,getBounds(),paint);
        canvas.drawRect(getBounds(),veil);
    }

    private final Paint veil=new Paint();

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
