package freed.cam.apis.basecamera.parameters.modes;

import com.troop.freedcam.R;

import java.util.ArrayList;
import java.util.List;

import freed.FreedApplication;
import freed.cam.apis.basecamera.CameraThreadHandler;
import freed.cam.apis.basecamera.CameraWrapperInterface;
import freed.cam.apis.basecamera.parameters.AbstractParameter;
import freed.settings.SettingKeys;

public class CameraSwitchParameter extends AbstractParameter {

    private static final String BACK_MONO_LABEL = "Back Mono";
    private int currentCamera;

    public CameraSwitchParameter() {
        super(null);
        currentCamera = settingsManager.GetCurrentCamera();
        setViewState(ViewState.Visible);
        fireStringValueChanged(getCamera(currentCamera));
    }

    public CameraSwitchParameter(CameraWrapperInterface cameraUiWrapper, SettingKeys.Key settingMode) {
        super(cameraUiWrapper, settingMode);
        currentCamera = settingsManager.GetCurrentCamera();
    }

    private boolean isHuaweiMonoAvailable() {
        int savedCam = settingsManager.GetCurrentCamera();
        if (savedCam == 0) {
            return settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).isSupported();
        }
        int[] camids = settingsManager.getCameraIds();
        if (camids != null && camids.length > 0) {
            settingsManager.SetCurrentCamera(0);
            boolean supported = settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).isSupported();
            settingsManager.SetCurrentCamera(savedCam);
            return supported;
        }
        return false;
    }

    private boolean isMonoSelectedOnBack0() {
        if (currentCamera != 0 || !settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).isSupported()) {
            return false;
        }
        String mode = settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).get();
        return FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Secondary).equals(mode);
    }

    @Override
    protected void setValue(String value, boolean setToCamera) {
        if (BACK_MONO_LABEL.equals(value)) {
            boolean wasOnCam0 = (currentCamera == 0);
            currentCamera = 0;
            settingsManager.SetCurrentCamera(0);
            if (settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).isSupported()) {
                settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).set(
                        FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Secondary));
            }
            if (wasOnCam0) {
                CameraThreadHandler.restartPreviewAsync();
            } else {
                CameraThreadHandler.restartCameraAsync();
            }
            fireStringValueChanged(BACK_MONO_LABEL);
            return;
        }

        String[] split = value.split(" ");
        int targetCamera = Integer.parseInt(split[1]);
        boolean wasOnSameCamera = (currentCamera == targetCamera);
        boolean wasMono = isMonoSelectedOnBack0();
        currentCamera = targetCamera;
        settingsManager.SetCurrentCamera(currentCamera);
        if (currentCamera == 0 && settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).isSupported()) {
            settingsManager.get(SettingKeys.DUAL_PRIMARY_CAMERA_MODE).set(
                    FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Primary));
        }
        if (wasOnSameCamera && wasMono) {
            CameraThreadHandler.restartPreviewAsync();
        } else {
            CameraThreadHandler.restartCameraAsync();
        }
        fireStringValueChanged(getCamera(currentCamera));
    }

    private String getCamera(int i)
    {
        if (i == 0 && isMonoSelectedOnBack0())
            return BACK_MONO_LABEL;
        if (settingsManager.getIsFrontCamera())
            return "Front " + i;
        else
            return "Back " + i;
    }

    @Override
    public String[] getStringValues() {
        int[] camids = settingsManager.getCameraIds();
        boolean hasMono = isHuaweiMonoAvailable();
        List<String> list = new ArrayList<>();
        for (int i = 0; i < camids.length; i++)
        {
            if (settingsManager.getCamIsFrontCamera(i))
                list.add("Front " + i);
            else {
                list.add("Back " + i);
                if (i == 0 && hasMono) {
                    list.add(BACK_MONO_LABEL);
                }
            }
        }
        return list.toArray(new String[0]);
    }
}
