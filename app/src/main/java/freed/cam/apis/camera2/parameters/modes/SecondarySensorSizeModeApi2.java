package freed.cam.apis.camera2.parameters.modes;

import android.annotation.TargetApi;
import android.os.Build;
import android.text.TextUtils;

import freed.cam.apis.basecamera.CameraThreadHandler;
import freed.cam.apis.camera2.Camera2;
import freed.settings.SettingKeys;

public class SecondarySensorSizeModeApi2 extends BaseModeApi2 {

    private String size = "5120x3840";
    public SecondarySensorSizeModeApi2(Camera2 cameraUiWrapper) {
        super(cameraUiWrapper, SettingKeys.SECONDARY_SENSOR_SIZE);
        String saved = settingsManager.get(SettingKeys.SECONDARY_SENSOR_SIZE).get();
        if (!TextUtils.isEmpty(saved)) {
            size = saved;
        }
        setViewState(ViewState.Visible);
    }

    @Override
    public void setStringValue(String valueToSet, boolean setToCamera)
    {
        boolean changed = !TextUtils.equals(size, valueToSet);
        size = valueToSet;
        settingsManager.get(SettingKeys.SECONDARY_SENSOR_SIZE).set(valueToSet);
        fireStringValueChanged(valueToSet);
        if (setToCamera && changed)
        {
            CameraThreadHandler.restartPreviewAsync();
        }
    }

    @Override
    public String getStringValue()
    {
        return size;
    }

    @TargetApi(Build.VERSION_CODES.LOLLIPOP)
    @Override
    public String[] getStringValues()
    {
        return settingsManager.get(SettingKeys.SECONDARY_SENSOR_SIZE).getValues();
    }
}
