package standin;

import android.app.Activity;
import android.app.WallpaperManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;

/** Sets a bright pink wallpaper, the hardest kind to read on and easy to spot in a picture of the screen. */
public class Paint extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Bitmap p = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888);
        p.eraseColor(Color.rgb(255, 90, 255));
        try {
            WallpaperManager.getInstance(this).setBitmap(p);
            Log.i("StandIn", "wallpaper set");
        } catch (Exception e) {
            Log.i("StandIn", "wallpaper failed: " + e);
        }
        finish();
    }
}
