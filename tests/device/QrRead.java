// Reads the QR code in a screenshot (e.g. the phone sign-in panel) and prints its text.
//   java -cp libs\zxing-core-3.5.3.jar tests\device\QrRead.java tests\device\shots\login.png
// Single-file source launch (JDK 11+); uses only zxing core, which the build already downloads.
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.EnumMap;
import java.util.Map;

public class QrRead {
    public static void main(String[] args) throws Exception {
        BufferedImage img = ImageIO.read(new File(args[0]));
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        BinaryBitmap bmp = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w, h, px)));
        System.out.println(new QRCodeReader().decode(bmp, hints).getText());
    }
}
