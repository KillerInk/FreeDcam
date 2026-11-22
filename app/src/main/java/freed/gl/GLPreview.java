package freed.gl;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.SurfaceHolder;
import android.view.TextureView;
import android.widget.FrameLayout;

import freed.cam.histogram.HistogramController;
import freed.gl.program.compute.FocusPeakComputeProgram;
import freed.utils.Log;

public class GLPreview extends GLSurfaceView {
    private static final String TAG =  GLPreview.class.getSimpleName();
    private static final java.util.concurrent.atomic.AtomicInteger INSTANCE_SEQ = new java.util.concurrent.atomic.AtomicInteger(0);
    MainRenderer mRenderer;
    private TextureView.SurfaceTextureListener surfaceTextureListener;
    private boolean focuspeak_enabled = false;
    private boolean zebra_enabled= false;
    private HistogramController histogramController;

    public enum PreviewProcessors
    {
        Normal,
        FocusPeak,
        Zebra,
        FocusPeak_Zebra,
    }

    public GLPreview(Context context) {
        super(context);
        init();
    }

    public GLPreview(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public void setHistogramController(HistogramController histogramController) {
        this.histogramController = histogramController;
    }

    public HistogramController getHistogramController() {
        return histogramController;
    }

    private volatile long lastFrameDrawnMs = System.currentTimeMillis();

    // GLSurfaceView has no public isSurfaceCreated(); track the surface lifecycle
    // ourselves. surfaceCreated -> true, surfaceDestroyed -> false. The watchdog must
    // stay SILENT while the surface is not live (paused view, or a stale instance whose
    // GL thread died) — that is what stops the endless WATCHDOG spam.
    private volatile boolean mSurfaceLive = false;
    private boolean isSurfaceCreated() { return mSurfaceLive; }

    // The watchdog Runnable + its main-thread handler, kept as fields so we can
    // CANCEL it. Without cancellation, each GLPreview instance (there is one per
    // activity recreation on HyperOS/MIUI) leaves a watchdog that re-posts itself
    // every 2s for the entire process lifetime — a leaked GLPreview whose render
    // thread died spams "no GL frame" forever.
    // Unique id so we can tell two (leaked) GLPreview instances apart in logcat —
    // the alternating WATCHDOG lines (histogram=true / histogram=false) prove there
    // are two instances; the id tells us which one is which.
    private final String instanceId;
    {
        int n = INSTANCE_SEQ.incrementAndGet();
        instanceId = "GLP" + n;
    }

    private final Handler watchdogHandler = new Handler(Looper.getMainLooper());
    private final Runnable watchdogRunnable = new Runnable() {
        @Override
        public void run() {
            // Stop the watchdog entirely once the view is no longer attached: a
            // detached/leaked GLPreview has no live surface, so its "no frame"
            // state is expected and must not be logged (this is what kills the
            // endless WATCHDOG spam from stale instances).
            if (!isAttachedToWindow())
                return;
            // A paused view (no GL surface) is NOT expected to draw — don't log it.
            if (!isSurfaceCreated())
                return;
            long now = System.currentTimeMillis();
            long gap = now - lastFrameDrawnMs;
            if (gap > 3000) {
                Log.e(TAG, "[" + instanceId + "] WATCHDOG: no GL frame for " + gap + "ms — render thread likely dead or stuck. "
                        + "Check logcat for SIGSEGV/tombstone. histogram=" + (histogramController != null && histogramController.isEnabled())
                        + " processors=" + mRenderer.getProcessors());
            }
            watchdogHandler.postDelayed(this, 2000);
        }
    };

    private void init() {
        mRenderer = new MainRenderer(this);
        setEGLContextClientVersion(3);
        setRenderer(mRenderer);
        setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);

        // Watchdog: if the GL render thread stops delivering frames for >3s
        // (dead from a native SIGSEGV, or stuck in a GL call), log it loudly
        // so the freeze is no longer silent. Cancelled in surfaceDestroyed /
        // onDetachedFromWindow so a dead/leaked preview stops spamming.
        watchdogHandler.postDelayed(watchdogRunnable, 3000);
    }

    /** Cancel the watchdog (idempotent). */
    private void stopWatchdog() {
        watchdogHandler.removeCallbacks(watchdogRunnable);
    }

    /** Public wrapper so the owning Preview (OpenGLPreview.clear()) can stop the
     *  watchdog when tearing the preview down. */
    public void stopWatchdogPublic() {
        stopWatchdog();
    }

    /** (Re)start the watchdog. */
    private void startWatchdog() {
        watchdogHandler.removeCallbacks(watchdogRunnable);
        watchdogHandler.postDelayed(watchdogRunnable, 3000);
    }

    // Called from MainRenderer.onDrawFrame (GL thread) — updates the watchdog timestamp.
    void onFrameDrawn() {
        lastFrameDrawnMs = System.currentTimeMillis();
    }

    public void fireOnSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int w, int h)
    {
        if (surfaceTextureListener != null)
            surfaceTextureListener.onSurfaceTextureAvailable(surfaceTexture,w,h);
    }

    public void fireOnSurfaceTextureDestroyed(SurfaceTexture surfaceTexture)
    {
        if (surfaceTextureListener != null)
            surfaceTextureListener.onSurfaceTextureDestroyed(surfaceTexture);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // (Re)arm the watchdog when the view is attached to the window — but ONLY
        // while the GL surface is actually alive. A paused view has no surface, and
        // re-arming here is what lets a stale/paused instance keep logging WATCHDOG
        // forever on HyperOS (the view stays attached to a window through resume).
        if (isSurfaceCreated()) {
            lastFrameDrawnMs = System.currentTimeMillis();
            startWatchdog();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        // A detached GLPreview has no live surface. Stop the watchdog so a stale/
        // leaked instance (there is one per activity recreation on HyperOS/MIUI)
        // does NOT keep logging "no GL frame" forever.
        stopWatchdog();
        super.onDetachedFromWindow();
    }

    public void surfaceCreated(SurfaceHolder holder) {
        super.surfaceCreated(holder);
        mSurfaceLive = true;
        mRenderer.setSize(holder.getSurfaceFrame().width(), holder.getSurfaceFrame().height());
        Log.d(TAG, "[" + instanceId + "] surfaceCreated texSize :" + holder.getSurfaceFrame().width() +"/"+ holder.getSurfaceFrame().height()
                + " attached=" + isAttachedToWindow());
        // A fresh surface means a live GL thread — reset the watchdog clock and re-arm.
        lastFrameDrawnMs = System.currentTimeMillis();
        startWatchdog();
    }

    public void surfaceDestroyed(SurfaceHolder holder) {
        mSurfaceLive = false;
        // Stop the watchdog: no surface = no frames expected, so don't spam.
        stopWatchdog();
        // Reset the renderer BEFORE super tears down the EGL surface / stops the GL
        // render thread. queueEvent() runs the reset on the GL thread (renderer state
        // is only valid there) and blocks until it is done, so it completes before
        // super.surfaceDestroyed() stops the thread.
        queueEvent(new Runnable() {
            @Override
            public void run() {
                mRenderer.onSurfaceDestroyed();
            }
        });
        super.surfaceDestroyed(holder);
    }

    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        super.surfaceChanged(holder, format, w, h);
        mRenderer.setSize(holder.getSurfaceFrame().width(), holder.getSurfaceFrame().height());
        Log.d(TAG, "texSize :" + holder.getSurfaceFrame().width() +"/"+ holder.getSurfaceFrame().height());
        if (surfaceTextureListener != null)
            surfaceTextureListener.onSurfaceTextureSizeChanged(mRenderer.getmSTexture(),w,h);
    }

    @Override
    public void onResume() {
        super.onResume();
        //mRenderer.onResume();
    }

    @Override
    public void onPause() {
        SurfaceTexture st = getSurfaceTexture();
        if (st != null)
            fireOnSurfaceTextureDestroyed(st);
        //mRenderer.onPause();
        super.onPause();
    }


    public SurfaceTexture getSurfaceTexture()
    {
        return mRenderer.getmSTexture();
    }


    public void setSurfaceTextureListener(TextureView.SurfaceTextureListener l) {
        this.surfaceTextureListener = l;
    }

    public void scale(int in_width, int in_height, int out_width, int out_height,boolean switchAspect)
    {
        //in w:1440 in h: 1080 out w: 2400 out h: 1080
        //in w:1440 in h: 1080 out w: 2560 out h: 1440
        Log.d(TAG, "in w: " + in_width + " in h: " + in_height + " out w: " + out_width + " out h: " + out_height);
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(in_width, in_height);


        if (!switchAspect) {

            if (in_height >= out_height) {
                layout.height = in_height;
                layout.width = in_width;
                layout.leftMargin = (out_width - in_width) / 2;
                layout.rightMargin = layout.leftMargin;
            }
            else {
                layout.height = Math.round((float) in_height * ((float) out_height / (float) in_height));
                layout.width = Math.round((float) in_width * ((float) out_height / (float) in_height));
                layout.leftMargin = (out_width - layout.width) / 2;
                layout.rightMargin = layout.leftMargin;
            }
        }
        else {
            int s = out_height - in_width;
            int ws = out_width +s;
            int hs = out_height - s;
            layout.height = ws;
            layout.width = hs;
            layout.leftMargin = (out_width - hs) / 2;
            layout.rightMargin = layout.leftMargin;
        }

        this.post(()-> this.setLayoutParams(layout));
    }

    public void setOrientation(int or)
    {
        mRenderer.getPreviewProgram().setOrientation(or);
    }

    public void setPreviewProcessors(PreviewProcessors processors)
    {
        mRenderer.setProgram(processors);
    }

    public void setFocusPeakColor(FocusPeakComputeProgram.Colors color)
    {
        mRenderer.getFocuspeakProgram().setPeak_color(color);
        requestRender();
    }

    public void setRed(boolean r)
    {
        mRenderer.getFocuspeakProgram().setRed(r);
        requestRender();
    }

    public void setGreen(boolean g)
    {
        mRenderer.getFocuspeakProgram().setGreen(g);
        requestRender();
    }

    public void setBlue(boolean b)
    {
        mRenderer.getFocuspeakProgram().setBlue(b);
        requestRender();
    }

    public void setFocuspeak_enabled(boolean focuspeak_enabled) {
        this.focuspeak_enabled = focuspeak_enabled;
        applyProgram();
    }

    public boolean isFocuspeak_enabled() {
        return focuspeak_enabled;
    }

    public void setZebra_enabled(boolean zebra_enabled) {
        this.zebra_enabled = zebra_enabled;
        applyProgram();
    }

    public boolean isZebra_enabled() {
        return zebra_enabled;
    }

    private void applyProgram()
    {
        if (zebra_enabled && focuspeak_enabled)
            setPreviewProcessors(PreviewProcessors.FocusPeak_Zebra);
        else if (zebra_enabled)
            setPreviewProcessors(PreviewProcessors.Zebra);
        else if (focuspeak_enabled)
        {
            setPreviewProcessors(PreviewProcessors.FocusPeak);
        }
        else
            setPreviewProcessors(PreviewProcessors.Normal);
    }

    public void setZebraHight(float high)
    {
        mRenderer.getClippingProgram().setZebra_high(high);
    }

    public void setZebraLow(float low)
    {
                mRenderer.getClippingProgram().setZebra_low(low);
    }

    public void setColorWaveForm(boolean on)
    {
        mRenderer.getWaveFormRGBProgram().setColorWaveForm(on);
    }

    public boolean isColorWaveForm()
    {
        return true;
    }
}
