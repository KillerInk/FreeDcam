package freed.gl;

import android.graphics.SurfaceTexture;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.Build;

import androidx.annotation.RequiresApi;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import freed.cam.histogram.HistogramChangedEvent;
import freed.cam.histogram.HistogramData;
import freed.cam.histogram.HistogramFeed;
import freed.gl.program.compute.AvgLumaComputeProgram;
import freed.gl.program.compute.ClippingComputeProgram;
import freed.gl.program.compute.FocusPeakComputeProgram;
import freed.gl.program.compute.HistogramComputeProgram;
import freed.gl.program.compute.WaveformComputeProgram;
import freed.gl.program.draw.OesProgram;
import freed.gl.program.draw.PreviewProgram;
import freed.gl.shader.Shader;
import freed.gl.shader.compute.AvgLumaComputeShader;
import freed.gl.shader.compute.ClippingComputeShader;
import freed.gl.shader.compute.FocuspeakComputeShader;
import freed.gl.shader.compute.HistogramShader;
import freed.gl.shader.compute.WaveformComputeShader;
import freed.gl.shader.fragment.OesFragmentShader;
import freed.gl.shader.fragment.PreviewFragmentShader;
import freed.gl.shader.vertex.OesVertexShader;
import freed.gl.shader.vertex.PreviewVertexShader;
import freed.gl.texture.GL2DTex;
import freed.gl.texture.GLCameraTex;
import freed.gl.texture.GLFrameBuffer;
import freed.gl.texture.SharedStorageBufferObject;
import freed.utils.Log;

public class MainRenderer implements GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener, HistogramFeed {


    private static final String TAG = MainRenderer.class.getSimpleName();

    private final int groupfactor = 8;
    private final int waveform_factor = 8;

    private boolean mGLInit = false;
    private boolean mUpdateST = false;
    private boolean drawing = false;

    private final GLPreview mView;

    private GLPreview.PreviewProcessors processors = GLPreview.PreviewProcessors.Normal;

    private final OesProgram oesProgram;
    private final PreviewProgram previewProgram;
    private final ClippingComputeProgram clippingComputeProgram;
    private final FocusPeakComputeProgram focusPeakComputeProgram;
    private final HistogramComputeProgram histogramComputeProgram;
    private final WaveformComputeProgram waveformComputeProgam;
    private final AvgLumaComputeProgram avgLumaComputeProgram;

    GLCameraTex cameraInputTextureHolder;
    GLFrameBuffer oesFrameBuffer;
    private final GL2DTex oesFbTexture;
    GLFrameBuffer processingBuffer1;
    GL2DTex processingTexture1;
    SharedStorageBufferObject histogramR_SSBO;
    SharedStorageBufferObject histogramG_SSBO;
    SharedStorageBufferObject histogramB_SSBO;
    SharedStorageBufferObject waveform_SSBO;
    SharedStorageBufferObject avgLuma_SSBO;

    // Histogram/waveform readback is throttled: glMapBufferRange is a synchronous
    // GPU→CPU readback that stalls the GL thread. Doing it every frame (30-60/s)
    // starves the preview, especially on Mali GPUs. ~15/s is visually identical
    // for a histogram/waveform overlay.
    private static final long READBACK_INTERVAL_MS = 66; // ~15 Hz
    private long lastReadbackMs = 0;
    // Luma for custom AE is read every frame (small 1-int buffer, cheap readback)
    // but we can also skip it on some frames — 30 Hz is enough for AE.
    private long lastLumaMs = 0;
    private static final long LUMA_INTERVAL_MS = 33; // ~30 Hz

    // Pending histogram/waveform SSBO references from previous frame.
    // The actual glMapBufferRange readback is deferred to the START of the next
    // onDrawFrame, when the GPU has already finished the previous frame's compute
    // shaders. This avoids the synchronous stall of glMapBufferRange happening
    // in the same frame as the compute dispatch (which would force the GPU to
    // finish the compute before returning).
    private SharedStorageBufferObject mPendingHistR = null;
    private SharedStorageBufferObject mPendingHistG = null;
    private SharedStorageBufferObject mPendingHistB = null;
    private SharedStorageBufferObject mPendingWaveform = null;
    private boolean mHasPendingHistogram = false;
    private boolean mHasPendingWaveform = false;

    int width;
    int height;


    public MainRenderer(GLPreview view) {
        mView = view;

        oesFrameBuffer = new GLFrameBuffer();
        oesFbTexture = new GL2DTex();

        cameraInputTextureHolder = new GLCameraTex();

        processingBuffer1 = new GLFrameBuffer();
        processingTexture1 = new GL2DTex();

       histogramR_SSBO = new SharedStorageBufferObject();
       histogramG_SSBO = new SharedStorageBufferObject();
       histogramB_SSBO = new SharedStorageBufferObject();
       waveform_SSBO = new SharedStorageBufferObject();
       avgLuma_SSBO = new SharedStorageBufferObject();

        float glesv = GlVersion.getGlesVersion();
        oesProgram = new OesProgram(glesv);
        previewProgram = new PreviewProgram(glesv);
        clippingComputeProgram = new ClippingComputeProgram(glesv);
        focusPeakComputeProgram = new FocusPeakComputeProgram(glesv);
        histogramComputeProgram = new HistogramComputeProgram(glesv);
        waveformComputeProgam = new WaveformComputeProgram(glesv);
        avgLumaComputeProgram = new AvgLumaComputeProgram(glesv);
    }

    public void setSize(int width, int height)
    {
        this.width = width;
        this.height = height;
    }

    public void setProgram(GLPreview.PreviewProcessors processors)
    {
        this.processors = processors;
    }



    @RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
    public void onDrawFrame(GL10 unused) {
        if (!mGLInit) {
            // The EGL context / surface was torn down (onSurfaceDestroyed set
            // mGLInit=false) but the GL render thread is still alive and has been
            // re-requested. onSurfaceCreated is the *normal* place to re-init, but
            // it does not always re-run after a surface destroy (e.g. when the
            // GLSurfaceView is re-attached after a pause/background, or when
            // changePreviewPostProcessing recreates the view on resume). If we just
            // returned here (the old behaviour) the renderer would stay uninitialized
            // FOREVER: every onDrawFrame bailed out, no frame was ever drawn, and the
            // preview was permanently black with the watchdog firing continuously.
            //
            // Instead, re-initialize on the spot so the preview recovers on the next
            // frame. createBuffers() recreates the FBOs/textures for the current
            // EGL context; cameraInputTextureHolder.create() recreates the
            // SurfaceTexture (which the camera is bound to); re-setting the frame
            // available listener and firing onSurfaceTextureAvailable re-arms the
            // camera so it pushes frames into the NEW SurfaceTexture.
            Log.d(TAG, "onDrawFrame: mGLInit was false — re-initializing GL resources");
            if (width > 0 && height > 0) {
                createBuffers();
                cameraInputTextureHolder.create(width, height);
                cameraInputTextureHolder.getSurfaceTexture().setOnFrameAvailableListener(this);
                mGLInit = true;
                // Re-notify the camera layer that a (new) preview SurfaceTexture is
                // available so it (re)binds the capture session to it. This is what
                // makes the preview come back after a surface destroy/re-attach.
                mView.fireOnSurfaceTextureAvailable(cameraInputTextureHolder.getSurfaceTexture(), width, height);
            }
            // If width/height are still 0 (surface not laid out yet), fall through to
            // the normal early-return below — the next surfaceChanged will set them.
        }
        if (!mGLInit) return;
        if (drawing) return;

        drawing = true;
        if (mUpdateST) {
            try {
                cameraInputTextureHolder.getSurfaceTexture().updateTexImage();
            } catch (RuntimeException ex) {
                Log.WriteEx(ex);
            } finally {
                mUpdateST = false;
            }
        }
        oesProgram.draw(cameraInputTextureHolder,oesFrameBuffer);

        // Read back histogram/waveform SSBO data from the PREVIOUS frame's compute
        // and send it to the controller. The readback (glMapBufferRange) happens
        // HERE at the start of the frame, when the GPU has already finished the
        // previous frame's compute shaders — no synchronous stall in the compute path.
        if (mHasPendingHistogram && mPendingHistR != null) {
            mView.getHistogramController().updateData(new HistogramData(
                mPendingHistR.getHistogramChannel(),
                mPendingHistG.getHistogramChannel(),
                mPendingHistB.getHistogramChannel()
            ));
            mPendingHistR = mPendingHistG = mPendingHistB = null;
            mHasPendingHistogram = false;
        }
        if (mHasPendingWaveform && mPendingWaveform != null) {
            mView.getHistogramController().setWaveFormData(
                mPendingWaveform.getHistogramChannel(), width, height/waveform_factor);
            mPendingWaveform = null;
            mHasPendingWaveform = false;
        }

        if ((mView.getHistogramController().getMeteringProcessor() != null
                && mView.getHistogramController().getMeteringProcessor().isMeteringEnabled())
                || mView.getHistogramController().isEnabled())
        {
            long now = System.currentTimeMillis();

            //custom ae — luma readback is small (1 int) but still a GPU sync point;
            // throttle to ~30 Hz to halve the number of sync stalls.
            if (mView.getHistogramController().getMeteringProcessor() != null
                    && mView.getHistogramController().getMeteringProcessor().isMeteringEnabled()
                    && now - lastLumaMs >= LUMA_INTERVAL_MS) {
                lastLumaMs = now;
                avgLuma_SSBO.clearBuffer();
                avgLumaComputeProgram.compute(width/16,height/16,oesFrameBuffer,avgLuma_SSBO);
                int[] l = avgLuma_SSBO.getHistogramChannel();
                // divide by total pixel count once here (shader accumulates raw sum)
                float luma = (float)l[0] / ((float)(width/16) * (float)(height/16) * 1000000f);
                mView.getHistogramController().getMeteringProcessor().setLuma(luma);
            }

            //histogram and waveform — compute for current frame; data consumed next frame (deferred readback).
            // Throttle the compute+readback to ~15 Hz: glMapBufferRange is a synchronous
            // GPU→CPU stall. Doing it every frame starves the preview on Mali GPUs.
            if (mView.getHistogramController().isEnabled()
                    && now - lastReadbackMs >= READBACK_INTERVAL_MS) {
                lastReadbackMs = now;
                histogramComputeProgram.computeFB(width/16,height/16,oesFrameBuffer,histogramR_SSBO,histogramG_SSBO,histogramB_SSBO);
                // Store SSBO references for deferred readback — the actual glMapBufferRange
                // happens at the start of the NEXT frame when the GPU is idle.
                mPendingHistR = histogramR_SSBO;
                mPendingHistG = histogramG_SSBO;
                mPendingHistB = histogramB_SSBO;
                mHasPendingHistogram = true;

                waveformComputeProgam.compute(width/64,height/waveform_factor,oesFrameBuffer,waveform_SSBO);
                mPendingWaveform = waveform_SSBO;
                mHasPendingWaveform = true;
            }
        }

        GLFrameBuffer.switchToDefaultFB();
        switch (processors)
        {
            case Normal:
                previewProgram.inverseOrientation(false);
                previewProgram.doClear();
                previewProgram.draw(oesFbTexture,null);
                break;
            case FocusPeak:
                focusPeakComputeProgram.compute(width/groupfactor,height/groupfactor,oesFbTexture.getId(), processingTexture1.getId());
                previewProgram.inverseOrientation(false);
                previewProgram.draw(processingTexture1,null);
                break;
            case Zebra:
                clippingComputeProgram.compute(width/groupfactor,height/groupfactor,oesFbTexture.getId(),processingTexture1.getId());
                previewProgram.inverseOrientation(false);
                previewProgram.draw(processingTexture1,null);
                break;
            case FocusPeak_Zebra:
                focusPeakComputeProgram.compute(width/groupfactor,height/groupfactor,oesFbTexture.getId(), processingTexture1.getId());
                clippingComputeProgram.compute(width/groupfactor,height/groupfactor, processingTexture1.getId(),oesFbTexture.getId());
                previewProgram.inverseOrientation(false);
                previewProgram.draw(oesFbTexture,null);
                break;
        }

        // only animate zebra pattern when zebra mode is active
        if (processors == GLPreview.PreviewProcessors.Zebra || processors == GLPreview.PreviewProcessors.FocusPeak_Zebra) {
            if (clippingComputeProgram.getFloat_position() <= 1000)
                clippingComputeProgram.setFloat_position(clippingComputeProgram.getFloat_position() +1);
            else
                clippingComputeProgram.setFloat_position(0);
        }
        drawing = false;
        mView.onFrameDrawn();
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {

        Log.d(TAG, "onSurface created " +width + "/" + height);

        createBuffers();
        cameraInputTextureHolder.create(width,height);
        float glesv = GlVersion.getGlesVersion();
        Log.d(TAG, "GlesVersion:" + glesv);

        Shader vertexShader = new OesVertexShader(glesv);
        histogramComputeProgram.setComputeShader(new HistogramShader(glesv));
        new WaveformComputeShader(glesv);

        oesProgram.create(vertexShader, new OesFragmentShader(glesv));
        previewProgram.create(new PreviewVertexShader(glesv),new PreviewFragmentShader(glesv));
        clippingComputeProgram.setComputeShader(new ClippingComputeShader(glesv));
        focusPeakComputeProgram.setComputeShader(new FocuspeakComputeShader(glesv));
        waveformComputeProgam.setComputeShader( new WaveformComputeShader(glesv));
        avgLumaComputeProgram.setComputeShader(new AvgLumaComputeShader(glesv));

        cameraInputTextureHolder.getSurfaceTexture().setOnFrameAvailableListener(this);
        mGLInit = true;
        mView.fireOnSurfaceTextureAvailable(cameraInputTextureHolder.getSurfaceTexture(),0,0);
    }

    private void createBuffers()
    {
        oesFrameBuffer.create();
        oesFbTexture.create(width,height);
        oesFrameBuffer.setOutputTexture(oesFbTexture);
        Log.d(TAG,"OesFramebuffer successful:" + oesFrameBuffer.isSuccessfulLoaded());

        processingBuffer1.create();
        processingTexture1.create(width,height);
        processingBuffer1.setOutputTexture(processingTexture1);
        Log.d(TAG,"FocuspeakFramebuffer successful:" + processingBuffer1.isSuccessfulLoaded());

        histogramR_SSBO.create(1,256);
        histogramG_SSBO.create(2,256);
        histogramB_SSBO.create(3,256);
        waveform_SSBO.create(1,height/waveform_factor* width);
        avgLuma_SSBO.create(1,1);

    }

    private void closeBuffers()
    {
        oesFrameBuffer.delete();
        oesFbTexture.delete();

        processingBuffer1.delete();
        processingTexture1.delete();
        histogramR_SSBO.delete();
        histogramG_SSBO.delete();
        histogramB_SSBO.delete();
        waveform_SSBO.delete();
        avgLuma_SSBO.delete();
    }

    public void onSurfaceChanged(GL10 unused, int width, int height) {
        Log.d(TAG, "onSurface changed " +width + "/" + height);
        this.width = width;
        this.height = height;
        closeBuffers();
        createBuffers();
        if (mView.getHistogramController().getMeteringProcessor() != null)
            mView.getHistogramController().getMeteringProcessor().setSize(width,height);
        GLES30.glViewport(0, 0, width, height);
    }

    public void onSurfaceDestroyed() {
        Log.d(TAG, "onSurface destroyed");
        // Reset GL state so a re-created surface starts clean. Without this, mGLInit
        // stays true and stale buffer/texture ids can be used after the EGL context
        // is torn down, causing a crash or a frozen preview on the next attach.
        mGLInit = false;
        mUpdateST = false;
        drawing = false;
        mHasPendingHistogram = false;
        mHasPendingWaveform = false;
        mPendingHistR = mPendingHistG = mPendingHistB = null;
        mPendingWaveform = null;
        lastReadbackMs = 0;
        lastLumaMs = 0;
    }


    public SurfaceTexture getmSTexture()
    {
        if (cameraInputTextureHolder != null)
            return cameraInputTextureHolder.getSurfaceTexture();
        return null;
    }


    public synchronized void onFrameAvailable(SurfaceTexture st) {
        mUpdateST = true;
        mView.requestRender();
    }


    public FocusPeakComputeProgram getFocuspeakProgram() {
        return focusPeakComputeProgram;
    }

    public ClippingComputeProgram getClippingProgram() {
        return clippingComputeProgram;
    }

    public PreviewProgram getPreviewProgram() {
        return previewProgram;
    }

    @Override
    public void setHistogramFeed(HistogramChangedEvent feed) {

    }

    public WaveformComputeProgram getWaveFormRGBProgram() {
        return waveformComputeProgam;
    }

    public GLPreview.PreviewProcessors getProcessors() {
        return processors;
    }

}
