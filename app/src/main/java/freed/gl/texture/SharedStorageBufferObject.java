package freed.gl.texture;



import static freed.gl.program.GLProgram.checkGlError;

import android.opengl.GLES31;
import android.os.Build;

import androidx.annotation.RequiresApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Arrays;

import freed.gl.program.GLProgram;
import freed.utils.Log;

public class SharedStorageBufferObject {
    IntBuffer ssbo;
    private int size_in_bytes;
    private int size;

    @RequiresApi(api = Build.VERSION_CODES.JELLY_BEAN_MR2)
    public void create(int index, int size)
    {
        this.size = size;
        size_in_bytes = size*4;
        ssbo = IntBuffer.allocate(1);
        GLES31.glGenBuffers(1,ssbo);
        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, ssbo.array()[0]);
        // Upload NULL data: the driver allocates GPU-side memory and we do NOT keep a
        // Java direct ByteBuffer pinned to this buffer. On several Qualcomm Adreno
        // drivers a long-lived Java-mapped direct buffer on an SSBO that gets re-uploaded
        // (clearBuffer) corrupts the allocator and later crashes the GL thread with a
        // SIGSEGV (silent preview freeze, nothing in the app log).
        GLES31.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, size_in_bytes, null, GLES31.GL_DYNAMIC_DRAW);
        GLES31.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, index, ssbo.array()[0]);
        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, 0);
        checkGlError("create SharedStorageBufferObject");
    }

    public int getId()
    {
        return ssbo.array()[0];
    }

    public void delete()
    {
        GLES31.glDeleteBuffers(1,ssbo);
    }

    @RequiresApi(api = Build.VERSION_CODES.JELLY_BEAN_MR2)
    public int[] getHistogramChannel()
    {
        int[] red = null;
        boolean mapped = false;
        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER,getId());
        GLProgram.checkGlError("bind ssbo");
        ByteBuffer buffer = (ByteBuffer)GLES31.glMapBufferRange(GLES31.GL_SHADER_STORAGE_BUFFER,0, size_in_bytes,GLES31.GL_MAP_READ_BIT);
        GLProgram.checkGlError("getBuffer");
        if (buffer != null)
        {
            mapped = true;
            buffer.order(ByteOrder.nativeOrder());
            IntBuffer intbuf = buffer.asIntBuffer();
            red = toArray(intbuf);
        }
        else
        {
            // glMapBufferRange returned null (e.g. GL_INVALID_OPERATION on some Adreno
            // drivers). Return a zeroed array instead of null so callers don't NPE.
            Log.e("SharedStorageBufferObject", "glMapBufferRange returned null, id=" + getId());
            red = new int[size];
        }
        if (mapped)
            GLES31.glUnmapBuffer(GLES31.GL_SHADER_STORAGE_BUFFER);
        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER,0);
        return red;
    }

    public int[] toArray(IntBuffer b) {
        if(b.hasArray()) {
            if(b.arrayOffset() == 0)
                return b.array();

            return Arrays.copyOfRange(b.array(), b.arrayOffset(), b.array().length);
        }

        b.rewind();
        int[] foo = new int[b.remaining()];
        b.get(foo);

        return foo;
    }

    public void clearBuffer()
    {
        // Zero the buffer in-place with glBufferSubData instead of re-allocating with
        // glBufferData(null). Re-allocation on every frame fragments GPU memory over
        // time, and the reallocation cost grows — a key contributor to the progressive
        // preview freeze when histogram+waveform are active.
        if (clearBuf == null)
            clearBuf = new byte[size_in_bytes];
        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, ssbo.array()[0]);
        GLES31.glBufferSubData(GLES31.GL_SHADER_STORAGE_BUFFER, 0, size_in_bytes,
                ByteBuffer.wrap(clearBuf));
        GLES31.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, 0);
    }
    // Reusable zeroed buffer for clearBuffer() — avoids per-frame allocation.
    private byte[] clearBuf;
}
