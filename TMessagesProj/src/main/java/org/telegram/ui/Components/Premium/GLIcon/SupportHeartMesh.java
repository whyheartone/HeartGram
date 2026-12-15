package org.telegram.ui.Components.Premium.GLIcon;

import android.content.Context;
import android.opengl.GLES20;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Support-only GLES2 geometry. The compact BINOBJ model shares one normal per vertex. */
final class SupportHeartMesh {
    private static final int STRIDE = 6 * Float.BYTES;
    private static final int MAX_VERTICES = 8192;
    private final int[] buffers = new int[2];
    private final int count;

    SupportHeartMesh(Context context, String asset, int positionAttribute, int normalAttribute) {
        try (DataInputStream source = new DataInputStream(
                new BufferedInputStream(context.getAssets().open(asset), 16384))) {
            int coordinates = source.readInt();
            int vertices = coordinates / 3;
            if (coordinates % 3 != 0 || vertices <= 0 || vertices > MAX_VERTICES) throw invalid(asset);
            ByteBuffer verticesBytes = ByteBuffer.allocateDirect(vertices * STRIDE).order(ByteOrder.nativeOrder());
            for (int i = 0; i < vertices; i++) {
                for (int axis = 0; axis < 3; axis++) verticesBytes.putFloat(i * STRIDE + axis * 4, source.readFloat());
            }
            if (source.readInt() != 2) throw invalid(asset);
            source.readFloat(); // Single unused UV.
            source.readFloat();
            if (source.readInt() != coordinates) throw invalid(asset);
            for (int i = 0; i < vertices; i++) {
                for (int axis = 0; axis < 3; axis++) verticesBytes.putFloat(i * STRIDE + (axis + 3) * 4, source.readFloat());
            }
            count = source.readInt();
            if (count <= 0 || count % 3 != 0 || count > 6 * vertices) throw invalid(asset);
            ByteBuffer indices = ByteBuffer.allocateDirect(count * Short.BYTES).order(ByteOrder.nativeOrder());
            for (int i = 0; i < count; i++) {
                int position = source.readInt();
                int uv = source.readInt();
                int normal = source.readInt();
                if (position < 0 || position >= vertices || uv != 0 || normal != position) throw invalid(asset);
                indices.putShort((short) position);
            }
            if (source.read() != -1) throw invalid(asset);
            // Invoke the API-24-safe Buffer signature, not ByteBuffer's newer covariant return.
            ((java.nio.Buffer) indices).flip();

            GLES20.glGenBuffers(buffers.length, buffers, 0);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffers[0]);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, verticesBytes.remaining(), verticesBytes, GLES20.GL_STATIC_DRAW);
            GLES20.glEnableVertexAttribArray(positionAttribute);
            GLES20.glEnableVertexAttribArray(normalAttribute);
            GLES20.glVertexAttribPointer(positionAttribute, 3, GLES20.GL_FLOAT, false, STRIDE, 0);
            GLES20.glVertexAttribPointer(normalAttribute, 3, GLES20.GL_FLOAT, false, STRIDE, 3 * Float.BYTES);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, buffers[1]);
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices.remaining(), indices, GLES20.GL_STATIC_DRAW);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read support geometry " + asset, e);
        }
    }

    private static IllegalArgumentException invalid(String asset) {
        return new IllegalArgumentException("Invalid indexed support geometry " + asset);
    }

    void draw() {
        // This icon owns its EGL context. Setup above stays bound across frames.
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, count, GLES20.GL_UNSIGNED_SHORT, 0);
    }

    void destroy() {
        GLES20.glDeleteBuffers(buffers.length, buffers, 0);
    }
}
