package com.android.oemextensions;

import android.hardware.camera2.CameraCharacteristics;
import java.util.ArrayList;

/* JADX INFO: loaded from: classes.dex */
public abstract class VendorUtil {
    public static long getVendorId(CameraCharacteristics cameraCharacteristics, int i) {
        ArrayList allVendorKeys = cameraCharacteristics.getNativeMetadata().getAllVendorKeys(CameraCharacteristics.Key.class);
        return (allVendorKeys == null || allVendorKeys.isEmpty()) ? i : ((CameraCharacteristics.Key) allVendorKeys.get(0)).getVendorId();
    }
}
