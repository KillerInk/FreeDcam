package freed.cam.apis.camera2.parameters.modes;

import android.annotation.TargetApi;
import android.hardware.camera2.CaptureRequest;
import android.os.Build;
import android.text.TextUtils;

import com.troop.freedcam.R;

import java.util.Map;

import camera2_hidden_keys.huawei.CaptureRequestHuawei;
import freed.FreedApplication;
import freed.cam.apis.basecamera.CameraThreadHandler;
import freed.cam.apis.camera2.Camera2;
import freed.settings.SettingKeys;
import freed.utils.Log;
import freed.utils.StringUtils;

/**
 * Created by troop on 29.03.2017.
 */
@TargetApi(Build.VERSION_CODES.LOLLIPOP)
public class DualCameraModeHuaweiApi2 extends BaseModeApi2
{
    private static final String TAG = DualCameraModeHuaweiApi2.class.getSimpleName();
    protected CaptureRequest.Key<Byte> parameterKey;
    private String appliedValue;

    public DualCameraModeHuaweiApi2(Camera2 cameraUiWrapper, SettingKeys.Key key, CaptureRequest.Key<Byte> parameterKey) {
        super(cameraUiWrapper, key, null);
        this.parameterKey = parameterKey;
        if (settingMode.isSupported()) {
            parameterValues = StringUtils.StringArrayToIntHashmap(settingMode.getValues());
            appliedValue = settingMode.get();
            if (TextUtils.isEmpty(appliedValue) || !parameterValues.containsKey(appliedValue)) {
                appliedValue = FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Primary);
                if (!parameterValues.containsKey(appliedValue) && !parameterValues.isEmpty()) {
                    appliedValue = parameterValues.keySet().iterator().next();
                }
                settingMode.set(appliedValue);
            }
            setViewState(ViewState.Visible);
        }
        else settingMode = null;
    }

    @Override
    public void setValue(String valueToSet, boolean setToCamera)
    {
        if (settingMode == null || parameterValues == null || TextUtils.isEmpty(valueToSet) || !parameterValues.containsKey(valueToSet)) {
            return;
        }
        boolean modeChanged = !TextUtils.equals(appliedValue, valueToSet);
        appliedValue = valueToSet;
        settingMode.set(valueToSet);

        Integer toset = parameterValues.get(valueToSet);
        boolean isMono = FreedApplication.getStringFromRessources(R.string.hw_dualcamera_Secondary).equals(valueToSet);

        if (toset != null && parameterKey != null) {
            try {
                captureSessionHandler.SetParameterRepeating(parameterKey, (byte) toset.intValue(), false);
            } catch (IllegalArgumentException ex) {
                Log.d(TAG, "Failed to set dualSensorMode: " + ex.getMessage());
            }
        }
        if (CaptureRequestHuawei.HUAWEI_MONO_MODE != null) {
            try {
                captureSessionHandler.SetParameterRepeating(CaptureRequestHuawei.HUAWEI_MONO_MODE, isMono ? (byte) 1 : (byte) 0, setToCamera && !modeChanged);
            } catch (IllegalArgumentException ex) {
                Log.d(TAG, "Failed to set monoMode: " + ex.getMessage());
            }
        } else if (setToCamera && !modeChanged) {
            captureSessionHandler.StartRepeatingCaptureSession();
        }

        fireStringValueChanged(valueToSet);

        if (setToCamera && modeChanged) {
            Log.d(TAG, "Dual/Mono mode changed to " + valueToSet + ", restarting preview session");
            CameraThreadHandler.restartPreviewAsync();
        }
    }

    @Override
    public String getStringValue()
    {
        if (settingMode == null)
            return "";
        if (!TextUtils.isEmpty(appliedValue))
            return appliedValue;
        String saved = settingMode.get();
        if (!TextUtils.isEmpty(saved))
            return saved;
        if (parameterKey != null && parameterValues != null) {
            Byte b = captureSessionHandler.getPreviewParameter(parameterKey);
            if (b != null) {
                int i = b.intValue();
                for (Map.Entry<String, Integer> s : parameterValues.entrySet())
                    if (s.getValue().equals(i))
                        return s.getKey();
            }
        }
        return "";
    }

    @Override
    public String[] getStringValues() {
        if (parameterValues == null)
            return new String[0];
        return parameterValues.keySet().toArray(new String[parameterValues.size()]);
    }
}
