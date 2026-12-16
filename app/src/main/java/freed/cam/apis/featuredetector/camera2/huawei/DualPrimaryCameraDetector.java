package freed.cam.apis.featuredetector.camera2.huawei;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;

import androidx.annotation.RequiresApi;

import com.troop.freedcam.R;

import java.util.LinkedHashMap;

import camera2_hidden_keys.huawei.CameraCharacteristicsHuawei;
import freed.FreedApplication;
import freed.cam.apis.camera2.modules.helper.HuaweiMonoHelper;
import freed.cam.apis.featuredetector.camera2.BaseParameter2Detector;
import freed.settings.SettingKeys;
import freed.settings.mode.SettingMode;
import freed.utils.Log;
import freed.utils.StringUtils;

public class DualPrimaryCameraDetector extends BaseParameter2Detector {
    private static final String TAG = DualPrimaryCameraDetector.class.getSimpleName();

    @RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
    @Override
    protected void findAndFillSettings(CameraCharacteristics cameraCharacteristics) {
        if (!settingsManager.hasCamera2Features()) {
            return;
        }
        Integer facing = HuaweiMonoHelper.safeGet(cameraCharacteristics, CameraCharacteristics.LENS_FACING);
        if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
            settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).setIsSupported(false);
            return;
        }

        CameraManager manager = (CameraManager) FreedApplication.getContext().getSystemService(Context.CAMERA_SERVICE);
        if (!HuaweiMonoHelper.isHuaweiMonoSupported(manager, cameraCharacteristics)) {
            return;
        }

        byte[] availDual = HuaweiMonoHelper.safeGet(cameraCharacteristics, CameraCharacteristicsHuawei.HUAWEI_AVAILABLE_DUAL_PRIMARY);
        int monoVal = HuaweiMonoHelper.getMonoDualSensorModeValue(cameraCharacteristics);

        String primaryLabel = FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Primary);
        String monoLabel = FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Secondary);
        String dualLabel = FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Dual);

        LinkedHashMap<String, Integer> map = new LinkedHashMap<>();
        map.put(primaryLabel, 0);
        map.put(monoLabel, monoVal);

        boolean hasDualBoth = false;
        if (availDual != null) {
            for (byte b : availDual) {
                if (b == 3) {
                    hasDualBoth = true;
                    break;
                }
            }
        }
        if (hasDualBoth) {
            map.put(dualLabel, 3);
        }

        SettingMode settingMode = settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE);
        settingMode.setIsSupported(true);
        settingMode.set(primaryLabel);
        settingMode.setValues(StringUtils.IntHashmapToStringArray(map));
        Log.d(TAG, "Detected Huawei Dual/Mono modes: " + map + " (physicalMonoId=" + HuaweiMonoHelper.findPhysicalMonoCameraId(manager, cameraCharacteristics) + ")");
    }
}
