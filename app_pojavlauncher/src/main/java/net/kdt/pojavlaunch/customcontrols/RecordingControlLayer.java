package net.kdt.pojavlaunch.customcontrols;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.os.Build;
import android.util.Log;
import android.view.AttachedSurfaceControl;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Toast;

import androidx.annotation.RequiresApi;

import net.kdt.pojavlaunch.R;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * A drawing-only child of the game window. A SurfaceControlViewHost would create a second
 * ViewRoot with its own input routing. The controls must remain siblings of MinecraftGLSurface
 * for split pointers, swipe targets, mouse capture and the editor.
 */
@RequiresApi(Build.VERSION_CODES.S)
final class RecordingControlLayer implements ViewTreeObserver.OnPreDrawListener {
    private static final String TAG = "RecordingControlLayer";

    private final ControlLayout layout;
    private final View drawer;
    private final View logger;
    private final int[] location = new int[2];
    private final Rect drawerBounds = new Rect();
    private final Rect dialogBounds = new Rect();
    private final Rect loggerBounds = new Rect();
    private final Rect bounds = new Rect();
    private View sideDialog;
    private SurfaceControl layer;
    private Surface surface;
    private int width, height, x, y;
    private boolean dirty = true;
    private boolean failed;

    RecordingControlLayer(ControlLayout layout, View drawer, View logger) {
        this.layout = layout;
        this.drawer = drawer;
        this.logger = logger;
    }

    boolean isActive() {
        return surface != null;
    }

    void markDirty() {
        dirty = true;
    }

    void onLayout() {
        sideDialog = layout.findViewById(R.id.side_dialog);
        dirty = true;
    }

    @Override
    public boolean onPreDraw() {
        if (failed || layout.getModifiable()) return true;
        if (!layout.isShown() || layout.getWindowVisibility() != View.VISIBLE
                || layout.getWidth() == 0 || layout.getHeight() == 0) {
            release();
            return true;
        }

        try {
            layout.getLocationInWindow(location);
            if (width != layout.getWidth() || height != layout.getHeight()
                    || (isActive() && (!surface.isValid() || !layer.isValid()))) release();
            boolean creating = !isActive();
            if (creating) {
                AttachedSurfaceControl root = layout.getRootSurfaceControl();
                if (root == null) return true;
                create(root);
            }
            boolean moved = x != location[0] || y != location[1];
            x = location[0];
            y = location[1];

            // These panels belong to the activity window, which is below our layer.
            updateClip(drawer, drawerBounds);
            updateClip(sideDialog, dialogBounds);
            updateClip(logger, loggerBounds);
            if (dirty) draw();
            if (creating || moved) {
                try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        t.setPosition(layer, x, y);
                    } else {
                        bounds.set(x, y, x + width, y + height);
                        t.setGeometry(layer, null, bounds, Surface.ROTATION_0);
                    }
                    t.setVisibility(layer, true).apply();
                }
                if (creating) layout.invalidate();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            release();
            Log.w(TAG, "Cannot exclude the controls layer, using normal drawing", e);
            Toast.makeText(layout.getContext(), R.string.hide_controls_recording_failed, Toast.LENGTH_LONG).show();
        }
        return true;
    }

    private void create(AttachedSurfaceControl root) throws ReflectiveOperationException {
        width = layout.getWidth();
        height = layout.getHeight();
        layer = new SurfaceControl.Builder()
                .setName("Amethyst touch controls")
                .setBufferSize(width, height)
                .setFormat(PixelFormat.RGBA_8888)
                .setOpaque(false)
                .build();
        try (SurfaceControl.Transaction t = root.buildReparentTransaction(layer)) {
            if (t == null) throw new IllegalStateException("No parent surface");
            // Android blocks normal reflection on this non-SDK method. Resolve just this call,
            // without changing process-wide exemptions or applying flags to the game window.
            HiddenApiBypass.invoke(SurfaceControl.Transaction.class, t, "setSkipScreenshot", layer, true);
            t.setLayer(layer, 1).setVisibility(layer, false).apply();
        }
        surface = new Surface(layer);
        dirty = true;
    }

    private void updateClip(View panel, Rect previous) {
        if (panel == null || !panel.isShown() || !panel.getGlobalVisibleRect(bounds)) {
            bounds.setEmpty();
        } else {
            bounds.offset(-x, -y);
        }
        if (!previous.equals(bounds)) {
            previous.set(bounds);
            dirty = true;
        }
    }

    private void draw() {
        dirty = false;
        Canvas canvas = surface.lockHardwareCanvas();
        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            if (!drawerBounds.isEmpty()) canvas.clipOutRect(drawerBounds);
            if (!dialogBounds.isEmpty()) canvas.clipOutRect(dialogBounds);
            if (!loggerBounds.isEmpty()) canvas.clipOutRect(loggerBounds);
            layout.drawTouchControls(canvas);
        } finally {
            surface.unlockCanvasAndPost(canvas);
        }
    }

    void release() {
        if (layer == null) return;
        if (surface != null) {
            surface.release();
            surface = null;
        }
        try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
            t.reparent(layer, null).apply();
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not detach controls layer", e);
        } finally {
            layer.release();
            layer = null;
            layout.invalidate();
        }
    }
}
