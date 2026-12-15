package freed.cam.apis.camera2.modules.helper;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.text.TextUtils;
import android.util.Size;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.troop.freedcam.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import camera2_hidden_keys.huawei.CameraCharacteristicsHuawei;
import camera2_hidden_keys.huawei.CaptureRequestHuawei;
import freed.FreedApplication;
import freed.cam.apis.camera2.CameraHolderApi2;
import freed.settings.SettingKeys;
import freed.settings.SettingsManager;
import freed.utils.Log;

/**
 * Helper centralizzato per il supporto al sensore monocromatico Huawei (Mate 10 Pro / Kirin 970
 * e dispositivi Huawei dual-primary RGB + Monochrome su EMUI 8-12).
 */
@RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
public final class HuaweiMonoHelper {

    private static final String TAG = HuaweiMonoHelper.class.getSimpleName();
    public static final int CAPABILITY_MONOCHROME = 12;
    public static final int CFA_MONO = 5;
    public static final int SCENE_MODE_PRO_PHOTO = 2;
    public static final int SCENE_MODE_WHITE_BLACK = 4;
    public static final int SCENE_MODE_PRO_WHITE_BLACK = 36;

    private HuaweiMonoHelper() {
    }

    @Nullable
    public static <T> T safeGet(@Nullable CameraCharacteristics chars, @Nullable CameraCharacteristics.Key<T> key) {
        if (chars == null || key == null) {
            return null;
        }
        try {
            return chars.get(key);
        } catch (IllegalArgumentException | NullPointerException ex) {
            return null;
        }
    }

    public static <T> void safeSet(@Nullable CaptureRequest.Builder builder, @Nullable CaptureRequest.Key<T> key, @Nullable T value) {
        if (builder == null || key == null || value == null) {
            return;
        }
        try {
            builder.set(key, value);
        } catch (IllegalArgumentException | NullPointerException ex) {
            Log.d(TAG, "Key not accepted by HAL: " + key.getName() + " (" + ex.getMessage() + ")");
        }
    }

    public static boolean isPureMonochromeCharacteristics(@Nullable CameraCharacteristics chars) {
        if (chars == null) {
            return false;
        }
        int[] caps = safeGet(chars, CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        if (caps != null) {
            for (int cap : caps) {
                if (cap == CAPABILITY_MONOCHROME) {
                    return true;
                }
            }
        }
        Integer cfa = safeGet(chars, CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
        if (cfa != null && cfa == CFA_MONO) {
            return true;
        }
        return false;
    }

    /**
     * Cerca su API 28+ l'eventuale ID della sub-camera fisica monocromatica associata alla
     * fotocamera logica posteriore (es. logica "0" -> fisica mono su EMUI 9/10/11/12).
     */
    @Nullable
    public static String findPhysicalMonoCameraId(@Nullable CameraManager manager, @Nullable CameraCharacteristics logicalChars) {
        if (manager == null || logicalChars == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return null;
        }
        Integer facing = safeGet(logicalChars, CameraCharacteristics.LENS_FACING);
        if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
            return null;
        }
        Set<String> physicalIds = logicalChars.getPhysicalCameraIds();
        if (physicalIds == null || physicalIds.isEmpty()) {
            return null;
        }
        String fallbackNoColorMatrixId = null;
        for (String physId : physicalIds) {
            try {
                CameraCharacteristics physChars = manager.getCameraCharacteristics(physId);
                Integer physFacing = safeGet(physChars, CameraCharacteristics.LENS_FACING);
                if (physFacing != null && physFacing != CameraCharacteristics.LENS_FACING_BACK) {
                    continue;
                }
                if (isPureMonochromeCharacteristics(physChars)) {
                    Log.d(TAG, "Found physical monochrome camera ID: " + physId);
                    return physId;
                }
                if (safeGet(physChars, CameraCharacteristics.SENSOR_COLOR_TRANSFORM1) == null
                        && safeGet(physChars, CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT) == null) {
                    fallbackNoColorMatrixId = physId;
                }
            } catch (CameraAccessException | IllegalArgumentException ex) {
                Log.d(TAG, "Unable to inspect physical camera " + physId + ": " + ex.getMessage());
            }
        }
        if (fallbackNoColorMatrixId != null) {
            Log.d(TAG, "Found fallback physical monochrome camera ID (no color matrix): " + fallbackNoColorMatrixId);
        }
        return fallbackNoColorMatrixId;
    }

    @Nullable
    public static CameraCharacteristics getPhysicalMonoCharacteristics(@Nullable CameraManager manager, @Nullable CameraCharacteristics logicalChars) {
        String monoId = findPhysicalMonoCameraId(manager, logicalChars);
        if (monoId == null || manager == null) {
            return null;
        }
        try {
            return manager.getCameraCharacteristics(monoId);
        } catch (CameraAccessException | IllegalArgumentException ex) {
            Log.WriteEx(ex);
            return null;
        }
    }

    public static byte getMonoDualSensorModeValue(@Nullable CameraCharacteristics chars) {
        Byte monoSupported = safeGet(chars, CameraCharacteristicsHuawei.HUAWEI_MONO_MODE_SUPPORTED);
        if (monoSupported != null && monoSupported > 0) {
            return monoSupported;
        }
        return (byte) 2;
    }

    public static boolean isHuaweiMonoSupported(@Nullable CameraManager manager, @Nullable CameraCharacteristics chars) {
        if (chars == null) {
            return false;
        }
        Integer facing = safeGet(chars, CameraCharacteristics.LENS_FACING);
        if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
            return false;
        }
        Byte monoSupported = safeGet(chars, CameraCharacteristicsHuawei.HUAWEI_MONO_MODE_SUPPORTED);
        if (monoSupported != null && monoSupported != 0) {
            return true;
        }
        byte[] dualPrimary = safeGet(chars, CameraCharacteristicsHuawei.HUAWEI_AVAILABLE_DUAL_PRIMARY);
        if (dualPrimary != null && dualPrimary.length > 1) {
            return true;
        }
        if (safeGet(chars, CameraCharacteristicsHuawei.HUAWEI_SENCONDARY_SENSOR_PIXEL_ARRAY_SIZE) != null) {
            return true;
        }
        return findPhysicalMonoCameraId(manager, chars) != null;
    }

    public static boolean isMonoModeSelected(@Nullable SettingsManager settingsManager) {
        if (settingsManager == null) {
            return false;
        }
        if (!settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).isSupported()) {
            return false;
        }
        String mode = settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).get();
        String monoLabel = FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Secondary);
        return monoLabel != null && monoLabel.equals(mode);
    }

    public static boolean isMonochromeCaptureActive(@Nullable CameraHolderApi2 cameraHolder, @Nullable SettingsManager settingsManager) {
        if (cameraHolder != null && isPureMonochromeCharacteristics(cameraHolder.characteristics)) {
            return true;
        }
        return isMonoModeSelected(settingsManager);
    }

    public static boolean isRawPictureFormat(@Nullable SettingsManager settingsManager) {
        if (settingsManager == null) {
            return false;
        }
        String picFormat = settingsManager.get(SettingKeys.PICTURE_FORMAT).get();
        if (TextUtils.isEmpty(picFormat)) {
            return false;
        }
        return picFormat.equals(FreedApplication.getStringFromRessources(R.string.pictureformat_dng16))
                || picFormat.equals(FreedApplication.getStringFromRessources(R.string.pictureformat_jpg_p_dng))
                || picFormat.equals(FreedApplication.getStringFromRessources(R.string.pictureformat_bayer))
                || picFormat.equals(FreedApplication.getStringFromRessources(R.string.pictureformat_dng10))
                || picFormat.equals(FreedApplication.getStringFromRessources(R.string.pictureformat_bayer10))
                || picFormat.equals(FreedApplication.getStringFromRessources(R.string.pictureformat_dng12));
    }

    public static boolean canPhysicalMonoStreamFormat(@Nullable CameraManager manager, @Nullable String monoId, int imageFormat) {
        if (manager == null || TextUtils.isEmpty(monoId)) {
            return false;
        }
        try {
            CameraCharacteristics physChars = manager.getCameraCharacteristics(monoId);
            StreamConfigurationMap map = safeGet(physChars, CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                return false;
            }
            Size[] sizes = map.getOutputSizes(imageFormat);
            return sizes != null && sizes.length > 0;
        } catch (CameraAccessException | IllegalArgumentException ex) {
            return false;
        }
    }

    public static List<Size> getMonoJpegSizes(@Nullable CameraManager manager, @Nullable CameraCharacteristics logicalChars) {
        List<Size> result = new ArrayList<>();
        if (logicalChars == null) {
            return result;
        }
        int[] subJpeg = safeGet(logicalChars, CameraCharacteristicsHuawei.HUAWEI_SENCONDARY_SENSOR_SUPPORTED_SIZE);
        if (subJpeg != null && subJpeg.length >= 2) {
            for (int i = 0; i + 1 < subJpeg.length; i += 2) {
                if (subJpeg[i] > 0 && subJpeg[i + 1] > 0) {
                    // Huawei filtra 5120x2880 in PhotoResolutionSupports.getMonoSupports()
                    if (subJpeg[i] == 5120 && subJpeg[i + 1] == 2880) {
                        continue;
                    }
                    Size s = new Size(subJpeg[i], subJpeg[i + 1]);
                    if (!result.contains(s)) {
                        result.add(s);
                    }
                }
            }
        }
        if (result.isEmpty()) {
            int[] subJpeg2 = safeGet(logicalChars, CameraCharacteristicsHuawei.HUAWEI_SENCONDARY_JPEG_SUPPORTED_SIZE);
            if (subJpeg2 != null && subJpeg2.length >= 2) {
                for (int i = 0; i + 1 < subJpeg2.length; i += 2) {
                    if (subJpeg2[i] > 0 && subJpeg2[i + 1] > 0) {
                        Size s = new Size(subJpeg2[i], subJpeg2[i + 1]);
                        if (!result.contains(s)) {
                            result.add(s);
                        }
                    }
                }
            }
        }
        if (result.isEmpty()) {
            CameraCharacteristics monoChars = getPhysicalMonoCharacteristics(manager, logicalChars);
            StreamConfigurationMap monoMap = safeGet(monoChars, CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (monoMap != null) {
                Size[] jpegSizes = monoMap.getOutputSizes(ImageFormat.JPEG);
                if (jpegSizes != null && jpegSizes.length > 0) {
                    result.addAll(Arrays.asList(jpegSizes));
                }
            }
        }
        if (result.isEmpty()) {
            Size rawFallback = getMonoRawSize(manager, logicalChars);
            if (rawFallback != null) {
                result.add(rawFallback);
            }
        }
        Collections.sort(result, Collections.reverseOrder(new CameraHolderApi2.CompareSizesByArea()));
        return result;
    }

    /**
     * Determina la dimensione RAW nativa del sensore monocromatico (20 MP = 5120x3840 su Mate 10 Pro).
     */
    @Nullable
    public static Size getMonoRawSize(@Nullable CameraManager manager, @Nullable CameraCharacteristics logicalChars) {
        if (logicalChars == null) {
            return null;
        }
        // 1. Sub-camera fisica monocromatica (API 28+)
        CameraCharacteristics monoChars = getPhysicalMonoCharacteristics(manager, logicalChars);
        if (monoChars != null) {
            StreamConfigurationMap monoMap = safeGet(monoChars, CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (monoMap != null) {
                Size[] rawSizes = monoMap.getOutputSizes(ImageFormat.RAW_SENSOR);
                if (rawSizes != null && rawSizes.length > 0) {
                    Size max = Collections.max(Arrays.asList(rawSizes), new CameraHolderApi2.CompareSizesByArea());
                    Log.d(TAG, "Mono RAW size from physical mono StreamConfigurationMap: " + max);
                    return max;
                }
            }
            Size hwRaw = parseHwCaptureRawSize(monoChars);
            if (hwRaw != null) {
                Log.d(TAG, "Mono RAW size from physical mono hwCaptureRawStreamConfigurations: " + hwRaw);
                return hwRaw;
            }
            Rect active = safeGet(monoChars, CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (active != null && active.width() > 0 && active.height() > 0) {
                Size s = new Size(active.width(), active.height());
                Log.d(TAG, "Mono RAW size from physical mono active array: " + s);
                return s;
            }
            Size pixelArray = safeGet(monoChars, CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
            if (pixelArray != null && pixelArray.getWidth() > 0 && pixelArray.getHeight() > 0) {
                Log.d(TAG, "Mono RAW size from physical mono pixel array: " + pixelArray);
                return pixelArray;
            }
        }

        // 2. Huawei hwSubActiveArraySize (es. [0, 0, 5120, 3840])
        int[] subActive = safeGet(logicalChars, CameraCharacteristicsHuawei.HUAWEI_SENCONDARY_SENSOR_PIXEL_ARRAY_SIZE);
        if (subActive != null) {
            if (subActive.length >= 4 && subActive[2] > 0 && subActive[3] > 0) {
                int w = subActive[2] - subActive[0];
                int h = subActive[3] - subActive[1];
                Size s = new Size(w > 0 ? w : subActive[2], h > 0 ? h : subActive[3]);
                Log.d(TAG, "Mono RAW size from HUAWEI_SENCONDARY_SENSOR_PIXEL_ARRAY_SIZE[4]: " + s);
                return s;
            } else if (subActive.length >= 2 && subActive[0] > 0 && subActive[1] > 0) {
                Size s = new Size(subActive[0], subActive[1]);
                Log.d(TAG, "Mono RAW size from HUAWEI_SENCONDARY_SENSOR_PIXEL_ARRAY_SIZE[2]: " + s);
                return s;
            }
        }

        // 3. Fallback su hwSubSensorJpegSize piu grande
        int[] subJpeg = safeGet(logicalChars, CameraCharacteristicsHuawei.HUAWEI_SENCONDARY_SENSOR_SUPPORTED_SIZE);
        if (subJpeg != null && subJpeg.length >= 2) {
            Size best = null;
            for (int i = 0; i + 1 < subJpeg.length; i += 2) {
                if (subJpeg[i] > 0 && subJpeg[i + 1] > 0) {
                    Size cand = new Size(subJpeg[i], subJpeg[i + 1]);
                    if (best == null || (long) cand.getWidth() * cand.getHeight() > (long) best.getWidth() * best.getHeight()) {
                        best = cand;
                    }
                }
            }
            if (best != null) {
                Log.d(TAG, "Mono RAW size from HUAWEI_SENCONDARY_SENSOR_SUPPORTED_SIZE: " + best);
                return best;
            }
        }

        // 4. Fallback su StreamConfigurationMap della fotocamera logica
        StreamConfigurationMap map = safeGet(logicalChars, CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map != null) {
            Size[] rawSizes = map.getOutputSizes(ImageFormat.RAW_SENSOR);
            if (rawSizes != null && rawSizes.length > 0) {
                return Collections.max(Arrays.asList(rawSizes), new CameraHolderApi2.CompareSizesByArea());
            }
        }
        return null;
    }

    @Nullable
    public static Size parseHwCaptureRawSize(@Nullable CameraCharacteristics chars) {
        int[] cfg = safeGet(chars, CameraCharacteristicsHuawei.HUAWEI_CAPTURE_RAW_STREAM_CONFIGURATIONS);
        if (cfg != null && cfg.length >= 3 && cfg[1] > 0 && cfg[2] > 0) {
            return new Size(cfg[1], cfg[2]);
        }
        return null;
    }

    /**
     * Popola i parametri di sessione richiesti dall'HAL Kirin 970 (SessionConfiguration.setSessionParameters)
     * prima di configureStreams, incluso cameraSessionSceneMode=36 (ProWhiteBlackPhotoMode).
     */
    public static void applyHuaweiSessionParameters(
            @Nullable CaptureRequest.Builder builder,
            @Nullable CameraHolderApi2 cameraHolder,
            @Nullable SettingsManager settingsManager) {
        if (builder == null || cameraHolder == null || settingsManager == null) {
            return;
        }
        boolean isMono = isMonochromeCaptureActive(cameraHolder, settingsManager);
        int sceneMode = isMono ? SCENE_MODE_PRO_WHITE_BLACK : SCENE_MODE_PRO_PHOTO;
        safeSet(builder, CaptureRequestHuawei.HUAWEI_CAMERA_FLAG, (byte) 1);
        safeSet(builder, CaptureRequestHuawei.HUAWEI_CAMERA_SESSION_SCENE_MODE, sceneMode);
        safeSet(builder, CaptureRequestHuawei.HUAWEI_CAMERA_SCENE_MODE, sceneMode);
        safeSet(builder, CaptureRequestHuawei.HUAWEI_PROFESSIONAL_MODE, (byte) 1);
        if (settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).isSupported()) {
            String mode = settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).get();
            String monoLabel = FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Secondary);
            String dualLabel = FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Dual);
            byte dualSensorValue;
            if (monoLabel.equals(mode)) {
                dualSensorValue = getMonoDualSensorModeValue(cameraHolder.characteristics);
            } else if (dualLabel.equals(mode)) {
                dualSensorValue = (byte) 3;
            } else {
                dualSensorValue = (byte) 0;
            }
            safeSet(builder, CaptureRequestHuawei.HUAWEI_DUAL_SENSOR_MODE, dualSensorValue);
            safeSet(builder, CaptureRequestHuawei.HUAWEI_MONO_MODE, isMono ? (byte) 1 : (byte) 0);
        } else if (isMono) {
            safeSet(builder, CaptureRequestHuawei.HUAWEI_MONO_MODE, (byte) 1);
        }
    }

    /**
     * Applica ai CaptureRequest.Builder di preview/capture i vendor tag Huawei estratti dall'app
     * Camera 11.1.4.335 (MonoModeExecutor, Activator, RawApplier, PhotoResolutionRequest).
     */
    public static void applyHuaweiModeAndRawTags(
            @Nullable CaptureRequest.Builder builder,
            @Nullable CameraHolderApi2 cameraHolder,
            @Nullable SettingsManager settingsManager,
            boolean isCaptureRequest,
            int jpegWidth,
            int jpegHeight) {
        if (builder == null || cameraHolder == null || settingsManager == null) {
            return;
        }
        applyHuaweiSessionParameters(builder, cameraHolder, settingsManager);

        boolean isMono = isMonochromeCaptureActive(cameraHolder, settingsManager);
        boolean isRaw = isRawPictureFormat(settingsManager);

        if (isCaptureRequest) {
            safeSet(builder, CaptureRequestHuawei.BUFFER_CAPTURE_MODE, isRaw ? (byte) 0 : (byte) 1);
            if (isRaw) {
                safeSet(builder, CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON);
            }
            if (jpegWidth > 0 && jpegHeight > 0 && isMono) {
                safeSet(builder, CaptureRequestHuawei.HUAWEI_REAL_JPEG_SIZE, new int[]{jpegWidth, jpegHeight});
                safeSet(builder, CaptureRequestHuawei.CONTROL_SIZE, new Size(jpegWidth, jpegHeight));
            }
        }
    }
}
