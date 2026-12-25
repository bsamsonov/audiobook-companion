package io.github.bsamsonov.audiobookcompanion;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

import android.media.AudioDeviceInfo;

/** Which removed output counts as unplugged headphones. */
final class HeadphonesTest {
    public static void main(String[] args) {
        for (int type : new int[]{AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST}) eq(true, Headphones.is(type));
        for (int type : new int[]{AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_BUILTIN_MIC,
                AudioDeviceInfo.TYPE_TELEPHONY, AudioDeviceInfo.TYPE_REMOTE_SUBMIX}) eq(false, Headphones.is(type));
        eq(false, Headphones.is(AudioDeviceInfo.TYPE_BLUETOOTH_SCO));   // the end of a call
        System.out.println("HeadphonesTest: OK");
    }
}
