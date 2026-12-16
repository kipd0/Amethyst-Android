package net.kdt.pojavlaunch.customcontrols;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.View;

import net.kdt.pojavlaunch.customcontrols.buttons.ControlInterface;
import net.kdt.pojavlaunch.customcontrols.handleview.EditControlSideDialog;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {31, 34, 36}, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ControlLayerTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private ControlLayout layout;
    private View game;
    private Button button;
    private RecordingControlLayer layer;
    private SurfaceTexture texture;

    // A control without the launcher's native key handling or Minecraft runtime.
    private static class Button extends View implements ControlInterface {
        Button(Context context) {
            super(context);
            setBackgroundColor(Color.RED);
        }

        public View getControlView() { return this; }
        public ControlData getProperties() { return null; }
        public void removeButton() {}
        public void cloneButton() {}
        public void sendKeyPresses(boolean down) {}
        public void loadEditValues(EditControlSideDialog dialog) {}
        public void setVisible(boolean visible) { setVisibility(visible ? VISIBLE : GONE); }
    }

    @Before
    public void setup() {
        layout = new ControlLayout(context);
        game = new View(context);
        game.setBackgroundColor(Color.BLUE);
        layout.addView(game, 160, 80);
        button = new Button(context);
        button.setX(30);
        layout.addView(button, 40, 40);
        layout.setMotionEventSplittingEnabled(true);
        layout.measure(View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY));
        layout.layout(0, 0, 160, 80);
    }

    @After
    public void tearDown() {
        if (layer != null) layer.release();
        if (texture != null) texture.release();
    }

    private void enable() {
        layout.enableRecordingLayer(new View(context), new View(context));
        layer = ReflectionHelpers.getField(layout, "mRecordingLayer");
    }

    // Simulate a ready surface. Only a real device can test the compositor and recorder.
    private void simulateActive() {
        enable();
        texture = new SurfaceTexture(false);
        SurfaceControl control = new SurfaceControl.Builder().setBufferSize(160, 80).setName("test").build();
        ReflectionHelpers.setField(layer, "layer", control);
        ReflectionHelpers.setField(layer, "surface", new Surface(texture));
    }

    private Bitmap draw(boolean controlsOnly) {
        Bitmap bitmap = Bitmap.createBitmap(160, 80, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (controlsOnly) layout.drawTouchControls(canvas);
        else layout.draw(canvas);
        return bitmap;
    }

    @Test
    public void defaultDrawsBothChildren() {
        assertNull(ReflectionHelpers.getField(layout, "mRecordingLayer"));
        Bitmap bitmap = draw(false);
        assertEquals(Color.RED, bitmap.getPixel(40, 20));
        assertEquals(Color.BLUE, bitmap.getPixel(20, 20));
    }

    @Test
    public void missingRootKeepsNormalDrawing() {
        ControlLayout host = new ControlLayout(context) {
            @Override public boolean isShown() { return true; }
            @Override public int getWindowVisibility() { return VISIBLE; }
        };
        host.layout(0, 0, 120, 70);
        layer = new RecordingControlLayer(host, new View(context), new View(context));
        assertTrue(layer.onPreDraw());
        assertFalse(layer.isActive());
    }

    @Test
    public void separateCanvasRendersOnlyVisibleControlsAtConfiguredPosition() {
        Bitmap bitmap = draw(true);
        assertEquals(Color.RED, bitmap.getPixel(40, 20));
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(20, 20));
        button.setVisibility(View.GONE);
        assertEquals(Color.TRANSPARENT, draw(true).getPixel(40, 20));
    }

    @Test
    public void activeLayerLeavesGamePixelsAndControlOpacityIntact() {
        simulateActive();
        button.setAlpha(0.7f);
        assertEquals(Color.BLUE, draw(false).getPixel(40, 20));
        assertEquals(0.7f, button.getAlpha(), 0.001f);
        assertSame(layout, button.getParent());
        assertEquals(View.VISIBLE, button.getVisibility());
        assertEquals(0.7 * 255, Color.alpha(draw(true).getPixel(40, 20)), 1);
    }

    @Test
    public void editorRestoresNormalDrawing() {
        simulateActive();
        layout.setModifiable(true);
        assertFalse(layer.isActive());
        assertEquals(Color.RED, draw(false).getPixel(40, 20));
    }

    @Test
    public void hiddenWindowReleasesLayer() {
        simulateActive();
        layout.onWindowVisibilityChanged(View.GONE);
        assertFalse(layer.isActive());
    }

    @Test
    public void onlyControlInvalidationsRequestLayerRedraw() {
        enable();
        ReflectionHelpers.setField(layer, "dirty", false);
        layout.onDescendantInvalidated(game, game);
        assertFalse((Boolean) ReflectionHelpers.getField(layer, "dirty"));
        layout.onDescendantInvalidated(button, button);
        assertTrue((Boolean) ReflectionHelpers.getField(layer, "dirty"));
    }

    @Test
    public void splitPointersReachOriginalGameAndControl() {
        simulateActive();
        StringBuilder events = new StringBuilder();
        View.OnTouchListener record = (view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN || event.getActionMasked() == MotionEvent.ACTION_UP) {
                events.append(view == button ? "button" : "game");
                events.append(event.getActionMasked() == MotionEvent.ACTION_DOWN ? " down " : " up ");
            }
            return true;
        };
        game.setOnTouchListener(record);
        button.setOnTouchListener(record);
        int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        dispatch(MotionEvent.ACTION_DOWN, 1);
        dispatch(MotionEvent.ACTION_POINTER_DOWN | second, 2);
        dispatch(MotionEvent.ACTION_POINTER_UP | second, 2);
        dispatch(MotionEvent.ACTION_UP, 1);
        assertEquals("button down game down game up button up ", events.toString());
    }

    private void dispatch(int action, int count) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = i;
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = i == 0 ? 40 : 120;
            coords[i].y = 20;
        }
        MotionEvent event = MotionEvent.obtain(0, 10, action, count, props, coords,
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        layout.dispatchTouchEvent(event);
        event.recycle();
    }
}
