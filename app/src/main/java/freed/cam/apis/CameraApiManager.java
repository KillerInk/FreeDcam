package freed.cam.apis;


import android.graphics.SurfaceTexture;
import android.os.Build;

import com.troop.freedcam.R;

import javax.inject.Inject;

import freed.FreedApplication;
import freed.cam.apis.basecamera.CameraThreadHandler;
import freed.cam.apis.basecamera.CameraWrapperInterface;
import freed.cam.apis.camera1.Camera1;
import freed.cam.apis.camera2.Camera2;
import freed.cam.apis.featuredetector.CameraFeatureDetector;
import freed.cam.event.camera.CameraHolderEvent;
import freed.cam.event.camera.CameraHolderEventHandler;
import freed.cam.event.capture.CaptureStateChangedEvent;
import freed.cam.event.capture.CaptureStateChangedEventHandler;
import freed.cam.event.module.ModuleChangedEvent;
import freed.cam.event.module.ModuleChangedEventHandler;
import freed.cam.previewpostprocessing.Preview;
import freed.cam.previewpostprocessing.PreviewController;
import freed.settings.SettingKeys;
import freed.settings.SettingsManager;
import freed.utils.BackgroundHandlerThread;
import freed.utils.Log;

public class CameraApiManager<C extends CameraWrapperInterface> implements Preview.PreviewEvent {
    private final String TAG = CameraApiManager.class.getSimpleName();



    private BackgroundHandlerThread backgroundHandlerThread;
    private final SettingsManager settingsManager;
    private C camera;
    private boolean PreviewSurfaceRdy;
    private final PreviewController previewController;
    private final CaptureStateChangedEventHandler captureStateChangedEventHandler;
    private final CameraHolderEventHandler cameraHolderEventHandler;
    private final ModuleChangedEventHandler moduleChangedEventHandler;

    @Inject
    public CameraApiManager(SettingsManager settingsManager, PreviewController previewController)
    {
        this.settingsManager = settingsManager;
        this.previewController = previewController;
        captureStateChangedEventHandler = new CaptureStateChangedEventHandler();
        cameraHolderEventHandler = new CameraHolderEventHandler();
        moduleChangedEventHandler = new ModuleChangedEventHandler();
        previewController.setPreviewEventListner(this);
    }

    public void init()
    {
        Log.d(TAG,"Create camera BackgroundHandler");
        backgroundHandlerThread = new BackgroundHandlerThread(TAG);
        backgroundHandlerThread.create();
        new CameraThreadHandler(backgroundHandlerThread.getThread().getLooper());

    }

    public void clearEventListners()
    {
        cameraHolderEventHandler.clear();
        moduleChangedEventHandler.clear();
        captureStateChangedEventHandler.clear();
    }

    public void destroy()
    {
        Log.d(TAG,"Destroy camera BackgroundHandler");
        backgroundHandlerThread.destroy();
        CameraThreadHandler.close();
    }

    private void loadFeatureDetector() {
        Log.d(TAG, "Start FeatureDetector");
        settingsManager.setAreFeaturesDetected(false);
        new CameraFeatureDetector().detectFeatures();
        switchCamera();
    }


    public void onResume()
    {
        Log.d(TAG, "onResume camera null:" + (camera == null) + " PreviewSurfaceRdy:" + PreviewSurfaceRdy + " cameraIsOpen:" + (camera != null && camera.isCameraOpen()));
        if (camera == null)
            switchCamera();
        if (!PreviewSurfaceRdy)
            changePreviewPostProcessing();
        else if (PreviewSurfaceRdy && !camera.isCameraOpen()) {
            Log.d(TAG, "startCameraAsync");
            CameraThreadHandler.startCameraAsync();
        }
    }

    public void  onPause()
    {
        Log.d(TAG, "onPause");
        if(camera != null
                && camera.getModuleHandler() != null
                && camera.getModuleHandler().getCurrentModule() != null
                && camera.getModuleHandler().getCurrentModule().ModuleName() != null
                && camera.getModuleHandler().getCurrentModule().ModuleName().equals(FreedApplication.getStringFromRessources(R.string.module_video))
                && camera.getModuleHandler().getCurrentModule().IsWorking())
            camera.getModuleHandler().getCurrentModule().DoWork();
        CameraThreadHandler.stopCameraAsync();
    }

    public void switchCamera()
    {
        backgroundHandlerThread.execute(new Runnable() {
            @Override
            public void run() {
                Log.d(TAG, "BackgroundHandler is null: " + (backgroundHandlerThread.getThread() == null) +
                        " features detected: " + settingsManager.getAreFeaturesDetected() + " app version changed: " + settingsManager.appVersionHasChanged());
                if ((!settingsManager.getAreFeaturesDetected() || settingsManager.appVersionHasChanged()))
                {
                    Log.d(TAG, "load featuredetector");
                    if (camera != null)
                        unloadCamera();
                    else
                        settingsManager.setshowHelpOverlay(true);
                    loadFeatureDetector();
                }
                else
                {
                    unloadCamera();
                    String api = settingsManager.getCamApi();
                    switch (api) {
                        case SettingsManager.API_2:
                            Log.d(TAG, "load camera2");
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                camera = (C) new Camera2();
                            }
                            break;
                        default:
                            Log.d(TAG, "load camera1");
                            camera = (C) new Camera1();
                            break;
                    }
                    CameraThreadHandler.setCameraInterface(camera);
                    cameraHolderEventHandler.setEventListner(camera);
                    camera.setCameraHolderEventHandler(cameraHolderEventHandler);
                    camera.setCaptureStateChangedEventHandler(captureStateChangedEventHandler);
                    camera.setModuleChangedEventHandler(moduleChangedEventHandler);
                    Log.d(TAG, "Camera Open:" + camera.isCameraOpen() + " Preview Rdy:"+ PreviewSurfaceRdy);
                    if (!camera.isCameraOpen() && PreviewSurfaceRdy)
                        CameraThreadHandler.startCameraAsync();
                }
            }
        });

    }

    public C getCamera()
    {
        return camera;
    }

    public void unloadCamera()
    {
        Log.d(TAG, "unloadCameraFragment");
        if (camera != null) {
            //kill the cam befor the fragment gets removed to make sure when
            //new cameraFragment gets created and its texture view is created the cam get started
            //when its done in textureview/surfaceview destroy method its already to late and we get a security ex lack of privilege
            camera.stopCamera();
            //CameraThreadHandler.stopCameraAsync();

            cameraHolderEventHandler.removeEventListner(camera);
            camera.setCameraHolderEventHandler(null);
            CameraThreadHandler.setCameraInterface(null);
        }
    }

    public void runFeatureDetector() {
        unloadCamera();
        boolean legacy = settingsManager.get(SettingKeys.OPEN_CAMERA_1_LEGACY).get();
        boolean showHelpOverlay = settingsManager.getShowHelpOverlay();
        String theme = settingsManager.get(SettingKeys.THEME).get();
        settingsManager.RESET();
        settingsManager.get(SettingKeys.OPEN_CAMERA_1_LEGACY).set(legacy);
        settingsManager.setshowHelpOverlay(showHelpOverlay);
        settingsManager.get(SettingKeys.THEME).set(theme);
        switchCamera();
    }

    public void changePreviewPostProcessing()
    {
        Log.d(TAG,"changePreviewPostProcessing()");
        PreviewSurfaceRdy = false;
        //CameraThreadHandler.stopCameraAsync();
        //previewController.setPreviewEventListner(null);
        previewController.changePreviewPostProcessing();
        //previewController.setPreviewEventListner(this);
    }

    @Override
    public void onPreviewAvailable(SurfaceTexture surface, int width, int height) {
        Log.d(TAG,"onPreviewAvailable");
        PreviewSurfaceRdy = true;
        // This callback means a (possibly brand-new) preview SurfaceTexture is
        // available — either the first one, or a fresh one after the GL surface was
        // destroyed and re-created (pause/background, or changePreviewPostProcessing
        // recreating the preview view on resume).
        //
        // If the camera is NOT open, start it (it will bind to this SurfaceTexture).
        // If the camera IS already open, it is still bound to the OLD SurfaceTexture
        // (the dead one), so a plain initCameraAsync() is not enough — we must
        // RESTART the camera so the capture session is torn down and re-created with
        // the NEW SurfaceTexture. Without this, the camera keeps pushing frames into
        // the dead texture and the new preview stays black.
        if (camera == null)
            return;
        if (!camera.isCameraOpen())
            CameraThreadHandler.startCameraAsync();
        else
            CameraThreadHandler.restartCameraAsync();
    }

    @Override
    public void onPreviewSizeChanged(SurfaceTexture surface, int width, int height) {
        Log.d(TAG,"onPreviewSizeChanged " +width + "/" + height);
    }

    @Override
    public boolean onPreviewDestroyed(SurfaceTexture surface) {
        Log.d(TAG,"onPreviewDestroyed");
        // Stop the camera SYNCHRONOUSLY on the camera thread, but ONLY when the preview
        // view is actually being removed (app exit / theme switch). We deliberately do
        // NOT reset PreviewSurfaceRdy here.
        //
        // Why: this callback fires in TWO situations:
        //   (1) A plain pause (Activity onPause -> GLPreview.onPause -> this). The
        //       SurfaceTexture is still valid and the SAME view/surface is restored on
        //       resume. The camera must stop here (buffer-pool leak), but the surface is
        //       NOT gone — so PreviewSurfaceRdy stays true, and onResume() will take the
        //       fast path (startCameraAsync) without recreating the preview.
        //   (2) A real view destroy (commitNow removeFragment / app exit). The
        //       SurfaceTexture is destroyed and a brand-new one is created on reopen.
        //       Here the camera must stop SYNCHRONOUSLY: an async stopCameraAsync()
        //       queued here races the reopen path's startCameraAsync on the SAME camera
        //       Handler — if the queue is consumed as [START, STOP], the freshly-opened
        //       camera gets closed again and the new SurfaceTexture gets no frames
        //       (black preview). Blocking until the close finishes guarantees the reopen
        //       only ever sees [STOP (done), START].
        //
        // In case (1) the synchronous stop is harmless (onPause's async stop becomes a
        // redundant no-op). In case (2) it is what fixes the black screen.
        if (camera != null && camera.isCameraOpen()) {
            Log.d(TAG, "onPreviewDestroyed: stopping camera synchronously (blocking)");
            final java.util.concurrent.CountDownLatch latch =
                    new java.util.concurrent.CountDownLatch(1);
            android.os.Handler cameraThreadHandler = CameraThreadHandler.getHandler();
            if (cameraThreadHandler != null) {
                cameraThreadHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            camera.stopCamera();
                        } finally {
                            latch.countDown();
                        }
                    }
                });
                try {
                    latch.await(2000, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                Log.d(TAG, "onPreviewDestroyed: camera closed synchronously");
            } else {
                camera.stopCamera();
            }
        }
        return false;
    }

    @Override
    public void onPreviewUpdated(SurfaceTexture surface) {
        Log.d(TAG,"onPreviewUpdated");
    }

    public void addEventListner(CameraHolderEvent event)
    {
        Log.d(TAG,"addEventListner " + event.getClass().getSimpleName());
        cameraHolderEventHandler.setEventListner(event);
    }

    public void removeEventListner(CameraHolderEvent event)
    {
        Log.d(TAG,"removeEventListner " + event.getClass().getSimpleName());
        cameraHolderEventHandler.removeEventListner(event);
    }

    public void addCaptureStateChangedEventListner(CaptureStateChangedEvent listner)
    {
        captureStateChangedEventHandler.setEventListner(listner);
    }

    public void removeCaptureStateChangedListner(CaptureStateChangedEvent listner)
    {
        captureStateChangedEventHandler.removeEventListner(listner);
    }

    public void addModuleChangedEventListner(ModuleChangedEvent listner)
    {
        moduleChangedEventHandler.setEventListner(listner);
    }

    public void removeModuleChangedEventListner(ModuleChangedEvent listner)
    {
        moduleChangedEventHandler.removeEventListner(listner);
    }
}
