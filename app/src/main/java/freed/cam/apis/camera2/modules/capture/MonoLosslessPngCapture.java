package freed.cam.apis.camera2.modules.capture;

import android.media.Image;
import android.os.Build;
import android.util.Size;

import androidx.annotation.RequiresApi;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import freed.cam.apis.basecamera.modules.ModuleInterface;
import freed.image.ImageSaveTask;
import freed.utils.Log;

/**
 * Cattura il piano luminanza (Y) non compresso di un frame YUV_420_888 dal sensore monocromatico
 * e lo codifica in un PNG 8-bit Grayscale (1 canale) 100% lossless, ruotato secondo l'orientamento.
 */
@RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
public class MonoLosslessPngCapture extends StillImageCapture {

    private static final String TAG = MonoLosslessPngCapture.class.getSimpleName();
    private static final byte[] PNG_SIGNATURE = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    public MonoLosslessPngCapture(Size size, int format, boolean setToPreview,
                                  ModuleInterface moduleInterface, String file_ending, int max_images) {
        super(size, format, setToPreview, moduleInterface, file_ending, max_images);
    }

    @Override
    protected void createTask() {
        if (result == null || image == null) {
            return;
        }
        File file = new File(getFilepath() + file_ending);
        try {
            int srcW = image.getWidth();
            int srcH = image.getHeight();
            Image.Plane yPlane = image.getPlanes()[0];
            int rowStride = yPlane.getRowStride();
            int pixelStride = yPlane.getPixelStride();
            ByteBuffer yBuf = yPlane.getBuffer();
            byte[] rawY = new byte[yBuf.remaining()];
            yBuf.get(rawY);

            int rot = ((orientation % 360) + 360) % 360;
            byte[] pngBytes = encodeGrayscalePng(rawY, srcW, srcH, rowStride, pixelStride, rot);

            ImageSaveTask saveTask = new ImageSaveTask(moduleInterface);
            saveTask.setBytesTosave(pngBytes, ImageSaveTask.JPEG);
            saveTask.setFilePath(file, externalSD);
            task = saveTask;
            Log.d(TAG, "Encoded lossless mono PNG " + srcW + "x" + srcH + " rot=" + rot + " bytes=" + pngBytes.length);
        } catch (Throwable t) {
            Log.WriteEx(t);
        } finally {
            image.close();
            image = null;
        }
    }

    private static byte[] encodeGrayscalePng(byte[] rawY, int srcW, int srcH,
                                             int rowStride, int pixelStride, int rotation) throws IOException {
        int outW = (rotation == 90 || rotation == 270) ? srcH : srcW;
        int outH = (rotation == 90 || rotation == 270) ? srcW : srcH;

        ByteArrayOutputStream idatBaos = new ByteArrayOutputStream(outW * outH / 2);
        Deflater deflater = new Deflater(4);
        try (DeflaterOutputStream dos = new DeflaterOutputStream(idatBaos, deflater, 65536)) {
            byte[] scanline = new byte[1 + outW];
            scanline[0] = 1; // PNG Sub filter (lossless, ~35% smaller on photo luma)
            for (int y = 0; y < outH; y++) {
                int prev = 0;
                for (int x = 0; x < outW; x++) {
                    int sx, sy;
                    switch (rotation) {
                        case 90:
                            sx = y;
                            sy = srcH - 1 - x;
                            break;
                        case 180:
                            sx = srcW - 1 - x;
                            sy = srcH - 1 - y;
                            break;
                        case 270:
                            sx = srcW - 1 - y;
                            sy = x;
                            break;
                        default:
                            sx = x;
                            sy = y;
                            break;
                    }
                    int idx = sy * rowStride + sx * pixelStride;
                    int val = (idx >= 0 && idx < rawY.length) ? (rawY[idx] & 0xFF) : 0;
                    scanline[1 + x] = (byte) ((val - prev) & 0xFF);
                    prev = val;
                }
                dos.write(scanline);
            }
            dos.finish();
        } finally {
            deflater.end();
        }
        byte[] idatData = idatBaos.toByteArray();

        ByteArrayOutputStream ihdrBaos = new ByteArrayOutputStream(13);
        DataOutputStream ihdr = new DataOutputStream(ihdrBaos);
        ihdr.writeInt(outW);
        ihdr.writeInt(outH);
        ihdr.writeByte(8); // bit depth: 8-bit
        ihdr.writeByte(0); // color type: 0 = Grayscale
        ihdr.writeByte(0); // compression: deflate
        ihdr.writeByte(0); // filter: adaptive
        ihdr.writeByte(0); // interlace: none
        ihdr.flush();

        ByteArrayOutputStream pngOut = new ByteArrayOutputStream(idatData.length + 128);
        DataOutputStream out = new DataOutputStream(pngOut);
        out.write(PNG_SIGNATURE);
        writeChunk(out, "IHDR", ihdrBaos.toByteArray());
        writeChunk(out, "IDAT", idatData);
        writeChunk(out, "IEND", new byte[0]);
        out.flush();
        return pngOut.toByteArray();
    }

    private static void writeChunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] typeBytes = type.getBytes("US-ASCII");
        out.writeInt(data.length);
        out.write(typeBytes);
        if (data.length > 0) {
            out.write(data);
        }
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        if (data.length > 0) {
            crc.update(data);
        }
        out.writeInt((int) crc.getValue());
    }
}
