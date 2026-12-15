package freed.cam.apis.featuredetector.camera2.huawei;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.util.Size;

import androidx.annotation.RequiresApi;

import java.util.ArrayList;
import java.util.List;

import freed.FreedApplication;
import freed.cam.apis.camera2.modules.helper.HuaweiMonoHelper;
import freed.cam.apis.featuredetector.camera2.BaseParameter2Detector;
import freed.settings.SettingKeys;
import freed.utils.Log;

public class SecondarySensorSizeDetector extends BaseParameter2Detector {
    private final String TAG = SecondarySensorSizeDetector.class.getSimpleName();
    @RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
    @Override
    protected void findAndFillSettings(CameraCharacteristics cameraCharacteristics) {
        CameraManager manager = (CameraManager) FreedApplication.getContext().getSystemService(Context.CAMERA_SERVICE);
        List<Size> monoSizes = HuaweiMonoHelper.getMonoJpegSizes(manager, cameraCharacteristics);
        if (!monoSizes.isEmpty()) {
            List<String> ls = new ArrayList<>(monoSizes.size());
            for (Size s : monoSizes) {
                ls.add(s.getWidth() + "x" + s.getHeight());
            }
            settingsManager.get(SettingKeys.SECONDARY_SENSOR_SIZE).setValues(ls.toArray(new String[0]));
            settingsManager.get(SettingKeys.SECONDARY_SENSOR_SIZE).setIsSupported(true);
            settingsManager.get(SettingKeys.SECONDARY_SENSOR_SIZE).set(ls.get(0));
            Log.d(TAG, "Secondary/Mono sensor JPEG sizes: " + ls);
        } else {
            Log.d(TAG, "Secondary/Mono sensor JPEG sizes not supported");
        }
    }
}
