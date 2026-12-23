package ai.tahadeab.aravision.core.inference

import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

object OfflineText {
    @Synchronized fun read(root:File,image:Bitmap):String {
        val engine=TessBaseAPI()
        try {
            check(engine.init(root.absolutePath+File.separator,"ara+eng"))
            engine.setImage(image)
            return engine.getUTF8Text().orEmpty().trim()
        } finally { engine.recycle() }
    }
}
