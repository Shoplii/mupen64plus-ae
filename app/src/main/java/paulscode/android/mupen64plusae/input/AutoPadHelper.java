package paulscode.android.mupen64plusae.input;

import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import paulscode.android.mupen64plusae.input.map.InputMap;
import paulscode.android.mupen64plusae.input.map.PlayerMap;

/**
 * AutoPad helper for Retroid Pocket 5 + GameSir Nova Lite (USB 2.4 GHz)
 * + PDP Afterglow Deluxe+ Audio Wired Controller (Switch 1, Generic.kl).
 *
 * Priorities:
 *   1. GameSir Nova Lite / HID GAMEPAD / standard external controllers
 *   2. PDP Afterglow wired Switch 1 controller (Generic.kl button remap)
 *   3. Other real external gamepads
 *   4. Built-in Retroid Pocket Controller ONLY when no external gamepad is connected
 */
public final class AutoPadHelper
{
    private static final String TAG = "M64AutoPad";
    public static final int MAX_PLAYERS = 4;

    private AutoPadHelper() {}

    /**
     * Matches AbstractProvider.axisToInputCode(axisCode, positiveDirection).
     */
    private static int axisCode(int axis, boolean positive)
    {
        return -(axis * 2 + (positive ? 1 : 2));
    }

    public static boolean isLikelyBuiltInName(String nameLower)
    {
        return nameLower.contains("retroid")
                || nameLower.contains("rp5")
                || nameLower.contains("odin")
                || nameLower.contains("builtin")
                || nameLower.contains("built-in");
    }

    public static boolean isGhostName(String nameLower)
    {
        return nameLower.contains("consumer")
                || nameLower.contains("system control")
                || nameLower.contains("wireless radio")
                || nameLower.contains("uinput-fpc")
                || nameLower.contains("fingerprint")
                || nameLower.contains("touchscreen")
                || nameLower.contains("headset")
                || nameLower.contains("mouse");
    }

    public static boolean isAfterglowSwitchGeneric(InputDevice device)
    {
        if (device == null)
            return false;
        String nameLower = safeLower(device.getName());
        boolean isAfterglow = nameLower.contains("afterglow")
                || nameLower.contains("performance designed products");
        if (!isAfterglow)
            return false;
        boolean[] has = device.hasKeys(KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_Z);
        return has != null && has.length >= 2 && has[0] && has[1];
    }

    public static boolean isRealGamepad(InputDevice device)
    {
        if (device == null || device.isVirtual())
            return false;

        int sources = device.getSources();
        boolean isGamepadOrJoystick =
                (sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                        || (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
        if (!isGamepadOrJoystick)
            return false;

        String nameLower = safeLower(device.getName());
        if (isGhostName(nameLower))
            return false;

        // Require analog X/Y stick ranges so phantom multimedia interfaces
        // (such as GameSir's "GAMEPAD CONSUMER CONTROL") are never selected.
        boolean hasX = device.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null
                || device.getMotionRange(MotionEvent.AXIS_X) != null;
        boolean hasY = device.getMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_JOYSTICK) != null
                || device.getMotionRange(MotionEvent.AXIS_Y) != null;

        if (!hasX || !hasY)
        {
            if (!isLikelyBuiltInName(nameLower) && !nameLower.contains("afterglow"))
                return false;
        }

        return true;
    }

    private static int priorityRank(InputDevice device)
    {
        String nameLower = safeLower(device.getName());
        if (isLikelyBuiltInName(nameLower))
            return 100; // Lowest priority: only used if no external controller exists
        if (nameLower.contains("gamesir") || nameLower.contains("hid gamepad") || nameLower.contains("xbox"))
            return 0;
        if (nameLower.contains("afterglow") || nameLower.contains("performance designed products"))
            return 1;
        return 2;
    }

    private static String safeLower(String s)
    {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }

    public static List<InputDevice> findActiveGamepads()
    {
        List<InputDevice> externals = new ArrayList<>();
        List<InputDevice> builtIns = new ArrayList<>();

        int[] ids = InputDevice.getDeviceIds();
        for (int id : ids)
        {
            InputDevice device = InputDevice.getDevice(id);
            if (!isRealGamepad(device))
            {
                if (device != null)
                {
                    String nameLower = safeLower(device.getName());
                    if (isGhostName(nameLower) && (device.getSources() & InputDevice.SOURCE_GAMEPAD) != 0)
                        Log.i(TAG, "Ignoring ghost HID device: " + device.getName() + " (id=" + id + ")");
                }
                continue;
            }

            String nameLower = safeLower(device.getName());
            // Check built-in name BEFORE device.isExternal() because RP5 reports isExternal()==true!
            if (isLikelyBuiltInName(nameLower) || !device.isExternal())
            {
                builtIns.add(device);
            }
            else
            {
                externals.add(device);
            }
        }

        List<InputDevice> selected = externals.isEmpty() ? builtIns : externals;
        Collections.sort(selected, new Comparator<InputDevice>()
        {
            @Override
            public int compare(InputDevice a, InputDevice b)
            {
                int ra = priorityRank(a);
                int rb = priorityRank(b);
                if (ra != rb)
                    return Integer.compare(ra, rb);
                return Integer.compare(a.getId(), b.getId());
            }
        });

        if (selected.size() > MAX_PLAYERS)
            return new ArrayList<>(selected.subList(0, MAX_PLAYERS));
        return selected;
    }

    /**
     * Clears and populates PlayerMap with prioritized real gamepads.
     * Returns an array of length 4 where index (player - 1) is the assigned InputDevice or null.
     */
    public static InputDevice[] autoAssign(PlayerMap playerMap)
    {
        InputDevice[] slots = new InputDevice[MAX_PLAYERS];
        List<InputDevice> gamepads = findActiveGamepads();
        if (gamepads.isEmpty())
            return slots;

        playerMap.unmapAll();
        playerMap.setEnabled(true);

        for (int i = 0; i < gamepads.size() && i < MAX_PLAYERS; i++)
        {
            InputDevice dev = gamepads.get(i);
            slots[i] = dev;
            playerMap.map(dev.getId(), i + 1);
            Log.i(TAG, "Assigned P" + (i + 1) + " -> " + dev.getName()
                    + " (id=" + dev.getId()
                    + ", afterglowGeneric=" + isAfterglowSwitchGeneric(dev)
                    + ", builtIn=" + isLikelyBuiltInName(safeLower(dev.getName())) + ")");
        }

        return slots;
    }

    /**
     * Builds an N64 InputMap tailored to the detected device.
     * - GameSir / external (Xbox layout): A=bottom (BUTTON_A), B=right (BUTTON_B)
     * - Afterglow wired Switch 1 (Generic.kl): A=bottom (BUTTON_B), B=right (BUTTON_C)
     * - Retroid Pocket 5 (Retro Nintendo layout): BUTTON_A->A, BUTTON_B->B
     */
    public static InputMap buildInputMapForDevice(InputDevice device)
    {
        InputMap map = new InputMap();

        // Analog stick (N64 main stick)
        map.map(axisCode(MotionEvent.AXIS_X, true), InputMap.AXIS_R);
        map.map(axisCode(MotionEvent.AXIS_X, false), InputMap.AXIS_L);
        map.map(axisCode(MotionEvent.AXIS_Y, true), InputMap.AXIS_D);
        map.map(axisCode(MotionEvent.AXIS_Y, false), InputMap.AXIS_U);

        // D-Pad (both hat axes and digital keycodes)
        map.map(axisCode(MotionEvent.AXIS_HAT_X, true), AbstractController.DPD_R);
        map.map(axisCode(MotionEvent.AXIS_HAT_X, false), AbstractController.DPD_L);
        map.map(axisCode(MotionEvent.AXIS_HAT_Y, true), AbstractController.DPD_D);
        map.map(axisCode(MotionEvent.AXIS_HAT_Y, false), AbstractController.DPD_U);
        map.map(KeyEvent.KEYCODE_DPAD_RIGHT, AbstractController.DPD_R);
        map.map(KeyEvent.KEYCODE_DPAD_LEFT, AbstractController.DPD_L);
        map.map(KeyEvent.KEYCODE_DPAD_DOWN, AbstractController.DPD_D);
        map.map(KeyEvent.KEYCODE_DPAD_UP, AbstractController.DPD_U);

        // C-Buttons on Right Stick (both Z/RZ and RX/RY variants)
        map.map(axisCode(MotionEvent.AXIS_Z, true), AbstractController.CPD_R);
        map.map(axisCode(MotionEvent.AXIS_Z, false), AbstractController.CPD_L);
        map.map(axisCode(MotionEvent.AXIS_RZ, true), AbstractController.CPD_D);
        map.map(axisCode(MotionEvent.AXIS_RZ, false), AbstractController.CPD_U);
        map.map(axisCode(MotionEvent.AXIS_RX, true), AbstractController.CPD_R);
        map.map(axisCode(MotionEvent.AXIS_RX, false), AbstractController.CPD_L);
        map.map(axisCode(MotionEvent.AXIS_RY, true), AbstractController.CPD_D);
        map.map(axisCode(MotionEvent.AXIS_RY, false), AbstractController.CPD_U);

        if (isAfterglowSwitchGeneric(device))
        {
            // PDP Afterglow Deluxe+ Audio Wired Controller under AOSP Generic.kl:
            //   b0 (Left)  = KEYCODE_BUTTON_A -> C-Left
            //   b1 (Bottom)= KEYCODE_BUTTON_B -> A
            //   b2 (Right) = KEYCODE_BUTTON_C -> B
            //   b3 (Top)   = KEYCODE_BUTTON_X -> C-Up
            //   b4 (L1)    = KEYCODE_BUTTON_Y -> L
            //   b5 (R1)    = KEYCODE_BUTTON_Z -> R
            //   b6 (L2)    = KEYCODE_BUTTON_L1 -> Z
            //   b7 (R2)    = KEYCODE_BUTTON_R1 -> Z
            //   b9 (Plus)  = KEYCODE_BUTTON_R2 -> Start
            map.map(KeyEvent.KEYCODE_BUTTON_B, AbstractController.BTN_A);
            map.map(KeyEvent.KEYCODE_BUTTON_C, AbstractController.BTN_B);
            map.map(KeyEvent.KEYCODE_BUTTON_X, AbstractController.CPD_U);
            map.map(KeyEvent.KEYCODE_BUTTON_A, AbstractController.CPD_L);
            map.map(KeyEvent.KEYCODE_BUTTON_Y, AbstractController.BTN_L);
            map.map(KeyEvent.KEYCODE_BUTTON_Z, AbstractController.BTN_R);
            map.map(KeyEvent.KEYCODE_BUTTON_L1, AbstractController.BTN_Z);
            map.map(KeyEvent.KEYCODE_BUTTON_R1, AbstractController.BTN_Z);
            map.map(KeyEvent.KEYCODE_BUTTON_R2, AbstractController.START);
        }
        else
        {
            // GameSir Nova Lite / Xbox-layout externals AND RP5 Retro mode:
            //   On GameSir (XInput/Xbox): BUTTON_A = bottom, BUTTON_B = right
            //   On RP5 (Retro Nintendo):  BUTTON_A = right ('A'), BUTTON_B = bottom ('B')
            map.map(KeyEvent.KEYCODE_BUTTON_A, AbstractController.BTN_A);
            map.map(KeyEvent.KEYCODE_BUTTON_B, AbstractController.BTN_B);
            map.map(KeyEvent.KEYCODE_BUTTON_X, AbstractController.CPD_L);
            map.map(KeyEvent.KEYCODE_BUTTON_Y, AbstractController.CPD_U);
            map.map(KeyEvent.KEYCODE_BUTTON_L1, AbstractController.BTN_L);
            map.map(KeyEvent.KEYCODE_BUTTON_R1, AbstractController.BTN_R);
            map.map(KeyEvent.KEYCODE_BUTTON_L2, AbstractController.BTN_Z);
            map.map(KeyEvent.KEYCODE_BUTTON_R2, AbstractController.BTN_Z);
            map.map(axisCode(MotionEvent.AXIS_LTRIGGER, true), AbstractController.BTN_Z);
            map.map(axisCode(MotionEvent.AXIS_BRAKE, true), AbstractController.BTN_Z);
            map.map(axisCode(MotionEvent.AXIS_RTRIGGER, true), AbstractController.BTN_Z);
            map.map(axisCode(MotionEvent.AXIS_GAS, true), AbstractController.BTN_Z);
            map.map(KeyEvent.KEYCODE_BUTTON_START, AbstractController.START);
        }

        return map;
    }
}
