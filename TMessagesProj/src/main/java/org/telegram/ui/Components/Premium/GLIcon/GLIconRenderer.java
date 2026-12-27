package org.telegram.ui.Components.Premium.GLIcon;

import static org.telegram.ui.Components.Premium.GLIcon.Icon3D.TYPE_DIAMOND;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;

import androidx.core.graphics.ColorUtils;

import org.telegram.ui.ActionBar.Theme;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class GLIconRenderer implements GLSurfaceView.Renderer {

    private int mWidth;
    private int mHeight;
    public Icon3D model;
    public float angleX = 0;
    public float angleX2 = 0;
    public volatile float angleX3 = 0;
    public volatile float diamondRoll = 0;
    public volatile float diamondResolutionScale = 1f;
    public static final int DIAMOND_BLUE = 0;
    public static final int DIAMOND_COOL = 2;
    public volatile int diamondAppearance = DIAMOND_BLUE;
    public float angleY = 0;
    // Additive page-scroll tilt, independent of touch/idle animation angles.
    public volatile float headerTilt = 0;
    public float white = 0;
    public float golden = 0;

    private static final float Z_NEAR = 1f;
    private static final float Z_FAR = 200f;

    private final float[] mMVPMatrix = new float[16];
    private final float[] mProjectionMatrix = new float[16];
    private final float[] mViewMatrix = new float[16];
    private final float[] mRotationMatrix = new float[16];
    Context context;

    Bitmap backgroundBitmap;

    public float gradientStartX;
    public float gradientStartY;
    public float gradientScaleX;
    public float gradientScaleY;

    public boolean forceNight;
    boolean night;
    int color1;
    int color2;

    public int colorKey1 = Theme.key_premiumStarGradient1;
    public int colorKey2 = Theme.key_premiumStarGradient2;

    public int customColor1 = 0;
    public int customColor2 = 0;

    // UI publishes a complete material; GL reads one pair even during a theme animation.
    // Publish a coherent angle pair to the GL thread without per-frame objects or locks.
    private volatile long supportPose;
    public void setSupportPose(float yaw, float pitch) {
        supportPose = ((long) Float.floatToRawIntBits(yaw) << 32)
                | (Float.floatToRawIntBits(pitch) & 0xffffffffL);
    }

    private volatile SupportMaterial supportMaterial;
    private record SupportMaterial(int light, int shade) {}

    public void setSupportMaterial(int light, int shade) {
        if (type == Icon3D.TYPE_SUPPORT_HEART) supportMaterial = new SupportMaterial(light, shade);
    }

    public int goldenColorKey1 = Theme.key_starsGradient1;
    public int goldenColorKey2 = Theme.key_starsGradient2;

    private final int style;
    private final int type;
    public final static int FRAGMENT_STYLE = 0;
    public final static int DIALOG_STYLE = 1;
    public boolean isDarkBackground;

    public GLIconRenderer(Context context, int style, int type) {
        this.context = context;
        this.style = style;
        this.type = type;
        if (type == Icon3D.TYPE_GOLDEN_STAR) {
            this.golden = 1f;
        }
        updateColors();
    }

    public static int loadShader(int type, String shaderSrc) {
        int shader;
        int[] compiled = new int[1];

        shader = GLES20.glCreateShader(type);

        if (shader == 0) {
            return 0;
        }

        GLES20.glShaderSource(shader, shaderSrc);
        GLES20.glCompileShader(shader);
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);

        if (compiled[0] == 0) {
            throw new RuntimeException("Could not compile program: "
                    + GLES20.glGetShaderInfoLog(shader) + " " + shaderSrc);
        }

        return shader;
    }

    public static void checkGlError(String glOperation, int program) {
        int error;
        while ((error = GLES20.glGetError()) != GLES20.GL_NO_ERROR) {
            throw new RuntimeException(glOperation + ": glError " + error + GLES20.glGetShaderInfoLog(program));
        }
    }

    public void onSurfaceCreated(GL10 glUnused, EGLConfig config) {
        GLES20.glClearColor(0f, 0f, 0f, 0f);
        if (type == Icon3D.TYPE_SUPPORT_HEART) {
            // The closed heart has consistent outward winding on both sides.
            GLES20.glEnable(GLES20.GL_CULL_FACE);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            Matrix.setLookAtM(mViewMatrix, 0, 0, 0, 100, 0f, 0f, 0f, 0f, 1f, 0f);
        } else {
            GLES20.glDisable(GLES20.GL_CULL_FACE);
        }
        if (model != null) {
            model.destroy();
        }
        model = new Icon3D(context, type);
        if (backgroundBitmap != null) {
            model.setBackground(backgroundBitmap);
        }
        if (isDarkBackground) {
            model.spec1 = 1f;
            model.spec2 = 0.2f;
        }
    }

    private final float[] supportModelView = new float[16];

    private float dt;
    public void setDeltaTime(float dt) {
        this.dt = dt;
    }

    public void onDrawFrame(GL10 glUnused) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

        Matrix.setIdentityM(mRotationMatrix, 0);
        if (type == Icon3D.TYPE_SUPPORT_HEART) {
            long pose = supportPose;
            float yaw = Float.intBitsToFloat((int) (pose >>> 32));
            float pitch = Float.intBitsToFloat((int) pose);
            if (pitch != 0f) Matrix.rotateM(mRotationMatrix, 0, -pitch, 1f, 0, 0f);
            Matrix.rotateM(mRotationMatrix, 0, -yaw, 0, 1.0f, 0);
            // Some Android 7 implementations don't promise in-place multiplication.
            Matrix.multiplyMM(supportModelView, 0, mViewMatrix, 0, mRotationMatrix, 0);
            Matrix.multiplyMM(mMVPMatrix, 0, mProjectionMatrix, 0, supportModelView, 0);
        } else {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            Matrix.setLookAtM(mViewMatrix, 0, 0, type == TYPE_DIAMOND ? 40 : 0, 100, 0f, 0f, 0f, 0f, 1.0f, 0.0f);
            Matrix.translateM(mRotationMatrix, 0, 0, angleX2, 0);
            Matrix.rotateM(mRotationMatrix, 0, -angleY - headerTilt, 1f, 0, 0f);
            Matrix.rotateM(mRotationMatrix, 0, -angleX - angleX3, 0, 1.0f, 0);
            Matrix.multiplyMM(mMVPMatrix, 0, mViewMatrix, 0, mRotationMatrix, 0);
            Matrix.multiplyMM(mMVPMatrix, 0, mProjectionMatrix, 0, mMVPMatrix, 0);
        }

        if (model != null) {
            if (type == TYPE_DIAMOND) {
                model.diamondYaw = (float) Math.toRadians(angleX + angleX3);
                // The Swift mesh renderer applies the resting pitch itself.
                model.diamondPitch = (float) Math.toRadians(angleY + headerTilt);
                model.diamondRoll = (float) Math.toRadians(diamondRoll);
                model.diamondResolutionScale = diamondResolutionScale;
                model.diamondAppearance = diamondAppearance;
            }
            model.night = night;
            final SupportMaterial material = supportMaterial;
            model.gradientColor1 = material == null ? color1 : material.light();
            model.gradientColor2 = material == null ? color2 : material.shade();
            model.draw(mMVPMatrix, mRotationMatrix, mWidth, mHeight, gradientStartX, gradientScaleX, gradientStartY, gradientScaleY, white, golden, dt);
        }
    }

    public void onSurfaceChanged(GL10 glUnused, int width, int height) {
        mWidth = width;
        mHeight = height;

        GLES20.glViewport(0, 0, mWidth, mHeight);
        float aspect = (float) width / height;

        final float fov;
        if (type == TYPE_DIAMOND) {
            fov = 12;
        } else {
            fov = 53.13f;
        }
        Matrix.perspectiveM(mProjectionMatrix, 0, fov, aspect, Z_NEAR, Z_FAR);
    }

    public void setBackground(Bitmap gradientTextureBitmap) {
        if (model != null) {
            model.setBackground(gradientTextureBitmap);
        }
        backgroundBitmap = gradientTextureBitmap;
    }

    public void updateColors() {
        night = forceNight || ColorUtils.calculateLuminance(Theme.getColor(Theme.key_dialogBackground)) < 0.5f;
        if (customColor1 != 0 && customColor2 != 0) {
            color1 = customColor1;
            color2 = customColor2;
        } else {
            color1 = ColorUtils.blendARGB(Theme.getColor(colorKey1), Theme.getColor(goldenColorKey1), golden);
            color2 = ColorUtils.blendARGB(Theme.getColor(colorKey2), Theme.getColor(goldenColorKey2), golden);
        }
        isDarkBackground = style == DIALOG_STYLE && ColorUtils.calculateLuminance(Theme.getColor(Theme.key_dialogBackground)) < 0.5f;
    }
}
