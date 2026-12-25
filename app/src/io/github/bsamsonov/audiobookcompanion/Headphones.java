package io.github.bsamsonov.audiobookcompanion;

import android.media.AudioDeviceInfo;

/** The outputs whose removal sends the voice to the loudspeaker. */
final class Headphones {
    // AudioDeviceInfo has the names since Android 12 and 13
    private static final int BLE_HEADSET = 26;
    private static final int BLE_SPEAKER = 27;
    private static final int BLE_BROADCAST = 30;

    private Headphones() {}

    /** Not the output of Bluetooth calls: it goes away after a call while the headset stays connected. */
    static boolean is(int type) {
        return switch (type) {
            case AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG,
                    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_AUX_LINE,
                    BLE_HEADSET, BLE_SPEAKER, BLE_BROADCAST -> true;
            default -> false;
        };
    }
}
