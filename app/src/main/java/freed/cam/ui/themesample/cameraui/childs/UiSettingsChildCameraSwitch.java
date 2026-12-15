/*
 *
 *     Copyright (C) 2015 Ingo Fuchs
 *     This program is free software; you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation; either version 2 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License along
 *     with this program; if not, write to the Free Software Foundation, Inc.,
 *     51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
 * /
 */

package freed.cam.ui.themesample.cameraui.childs;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import com.troop.freedcam.R;

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;
import freed.FreedApplication;
import freed.cam.apis.basecamera.CameraThreadHandler;
import freed.cam.apis.basecamera.CameraWrapperInterface;
import freed.settings.SettingKeys;
import freed.settings.SettingsManager;

/**
 * Created by troop on 13.06.2015.
 */
@AndroidEntryPoint
public class UiSettingsChildCameraSwitch extends UiSettingsChild
{
    private static final String BACK_MONO_LABEL = "Back Mono";
    private int currentCamera;

    @Inject
    SettingsManager settingsManager;

    public UiSettingsChildCameraSwitch(Context context) {
        super(context);
    }

    public UiSettingsChildCameraSwitch(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void init(Context context) {
        super.init(context);
    }

    public void SetCameraUiWrapper(CameraWrapperInterface cameraUiWrapper)
    {

        setVisibility(View.VISIBLE);
        currentCamera = settingsManager.GetCurrentCamera();
        binding.textView2.setText(getCamera(currentCamera));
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
    public void SetValue(String value)
    {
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
            binding.textView2.setText(BACK_MONO_LABEL);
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
        binding.textView2.setText(getCamera(currentCamera));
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
    public String[] GetValues() {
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

    @Override
    public void onClick(View v) {
        super.onClick(v);
    }
}
