package net.kdt.pojavlaunch.customcontrols;

@androidx.annotation.Keep
public class ControlJoystickData extends ControlData {

    // Null for independent joysticks and layouts saved before drawer linking.
    public String linkedDrawerId;

    /* Whether the joystick can stay forward */
    public boolean forwardLock = false;
    /*
     * Whether the finger tracking is absolute (joystick jumps to where you touched)
     * or relative (joystick stays in the center)
     */
    public boolean absolute = false;

    public ControlJoystickData(){
        super();
    }

    public ControlJoystickData(ControlJoystickData properties) {
        super(properties);
        linkedDrawerId = properties.linkedDrawerId;
        forwardLock = properties.forwardLock;
        absolute = properties.absolute;
    }
}
