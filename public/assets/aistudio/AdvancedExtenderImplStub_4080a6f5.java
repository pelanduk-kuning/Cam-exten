package com.android.oemextensions;

import android.content.Context;
import android.graphics.Rect;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.impl.CameraMetadataNative;
import android.hardware.camera2.params.MeteringRectangle;
import android.util.Log;
import android.util.Range;
import androidx.camera.extensions.impl.service.CameraMetadataWrapper;
import androidx.camera.extensions.impl.service.IAdvancedExtenderImpl;
import androidx.camera.extensions.impl.service.ISessionProcessorImpl;
import androidx.camera.extensions.impl.service.LatencyRange;
import androidx.camera.extensions.impl.service.Size;
import androidx.camera.extensions.impl.service.SizeList;
import com.oplus.ocs.camera.extensions.ExtensionClient;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitAdvancedExtenderImpl;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/* JADX INFO: loaded from: classes.dex */
public class AdvancedExtenderImplStub extends IAdvancedExtenderImpl.Stub {
    private Context mContext;
    private UnitAdvancedExtenderImpl mDelegate;
    private int mExtensionType;
    private String mCurrentCameraId = null;
    private Map mCharacteristicsMap = new HashMap();

    public AdvancedExtenderImplStub(Context context, int i) {
        this.mContext = null;
        this.mExtensionType = -1;
        this.mDelegate = null;
        this.mContext = context;
        this.mExtensionType = i;
        try {
            this.mDelegate = ExtensionClient.getInstance().getExtensionDelegate(i);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public boolean isExtensionAvailable(String str, Map map) {
        UnitAdvancedExtenderImpl unitAdvancedExtenderImpl = this.mDelegate;
        return unitAdvancedExtenderImpl != null && unitAdvancedExtenderImpl.isExtensionAvailable(str, getCharacteristicsMap(map));
    }

    public void init(String str, Map map) {
        this.mCurrentCameraId = str;
        UnitAdvancedExtenderImpl unitAdvancedExtenderImpl = this.mDelegate;
        if (unitAdvancedExtenderImpl == null) {
            return;
        }
        unitAdvancedExtenderImpl.init(str, getCharacteristicsMap(map));
    }

    public LatencyRange getEstimatedCaptureLatencyRange(String str, Size size, int i) {
        UnitAdvancedExtenderImpl unitAdvancedExtenderImpl = this.mDelegate;
        if (unitAdvancedExtenderImpl == null) {
            Log.e("AdvancedExtenderImplStub", "getEstimatedCaptureLatencyRange, mDelegate is null");
            return null;
        }
        Range estimatedCaptureLatencyRange = unitAdvancedExtenderImpl.getEstimatedCaptureLatencyRange(str, new android.util.Size(size.width, size.height), i);
        LatencyRange latencyRange = new LatencyRange();
        latencyRange.min = ((Long) estimatedCaptureLatencyRange.getLower()).longValue();
        latencyRange.max = ((Long) estimatedCaptureLatencyRange.getUpper()).longValue();
        return latencyRange;
    }

    private CameraCharacteristics getCameraCharacteristics(String str) {
        CameraCharacteristics cameraCharacteristics = (CameraCharacteristics) this.mCharacteristicsMap.get(str);
        if (cameraCharacteristics != null) {
            return cameraCharacteristics;
        }
        try {
            CameraCharacteristics cameraCharacteristics2 = ((CameraManager) this.mContext.getSystemService(CameraManager.class)).getCameraCharacteristics(str);
            this.mCharacteristicsMap.put(str, cameraCharacteristics2);
            return cameraCharacteristics2;
        } catch (CameraAccessException e) {
            Log.e("AdvancedExtenderImplStub", "Cannot get CameraCharacteristics", e);
            return null;
        }
    }

    private static List getSupportedSizeByFormat(Map map) {
        ArrayList arrayList = new ArrayList();
        for (Map.Entry entry : map.entrySet()) {
            SizeList sizeList = new SizeList();
            sizeList.sizes = new ArrayList();
            for (android.util.Size size : (List) entry.getValue()) {
                Size size2 = new Size();
                size2.width = size.getWidth();
                size2.height = size.getHeight();
                sizeList.sizes.add(size2);
            }
            sizeList.format = ((Integer) entry.getKey()).intValue();
            arrayList.add(sizeList);
        }
        return arrayList;
    }

    public List getSupportedPreviewOutputResolutions(String str) {
        UnitAdvancedExtenderImpl unitAdvancedExtenderImpl = this.mDelegate;
        if (unitAdvancedExtenderImpl == null) {
            return null;
        }
        return getSupportedSizeByFormat(unitAdvancedExtenderImpl.getSupportedPreviewOutputResolutions(str));
    }

    public List getSupportedCaptureOutputResolutions(String str) {
        UnitAdvancedExtenderImpl unitAdvancedExtenderImpl = this.mDelegate;
        if (unitAdvancedExtenderImpl == null) {
            return null;
        }
        return getSupportedSizeByFormat(unitAdvancedExtenderImpl.getSupportedCaptureOutputResolutions(str));
    }

    public List getSupportedYuvAnalysisResolutions(String str) {
        UnitAdvancedExtenderImpl unitAdvancedExtenderImpl = this.mDelegate;
        if (unitAdvancedExtenderImpl == null) {
            return null;
        }
        List<android.util.Size> supportedYuvAnalysisResolutions = unitAdvancedExtenderImpl.getSupportedYuvAnalysisResolutions(str);
        SizeList sizeList = new SizeList();
        sizeList.format = 35;
        sizeList.sizes = new ArrayList();
        for (android.util.Size size : supportedYuvAnalysisResolutions) {
            Size size2 = new Size();
            size2.width = size.getWidth();
            size2.height = size.getHeight();
            sizeList.sizes.add(size2);
        }
        return Arrays.asList(sizeList);
    }

    public ISessionProcessorImpl getSessionProcessor() {
        if (this.mDelegate == null) {
            Log.e("AdvancedExtenderImplStub", "getSessionProcessor, mDelegate is null");
            return null;
        }
        return new SessionProcessorStubImpl(this.mContext, getCameraCharacteristics(this.mCurrentCameraId), this.mDelegate.createSessionProcessor());
    }

    public CameraMetadataWrapper getAvailableCaptureRequestKeys() {
        CameraMetadataWrapper cameraMetadataWrapper = new CameraMetadataWrapper(VendorUtil.getVendorId(getCameraCharacteristics(this.mCurrentCameraId), Integer.parseInt(this.mCurrentCameraId)));
        Map supportedCaptureRequestKeys = getSupportedCaptureRequestKeys(this.mCurrentCameraId);
        for (CaptureRequest.Key key : supportedCaptureRequestKeys.keySet()) {
            cameraMetadataWrapper.set(key, supportedCaptureRequestKeys.get(key));
        }
        return cameraMetadataWrapper;
    }

    public CameraMetadataWrapper getAvailableCaptureResultKeys() {
        CameraMetadataWrapper cameraMetadataWrapper = new CameraMetadataWrapper(VendorUtil.getVendorId(getCameraCharacteristics(this.mCurrentCameraId), Integer.parseInt(this.mCurrentCameraId)));
        Map supportedCaptureResultKeys = getSupportedCaptureResultKeys(this.mCurrentCameraId);
        for (CaptureResult.Key key : supportedCaptureResultKeys.keySet()) {
            cameraMetadataWrapper.set(key, supportedCaptureResultKeys.get(key));
        }
        return cameraMetadataWrapper;
    }

    private Map getSupportedCaptureRequestKeys(String str) {
        HashMap map = new HashMap();
        map.put(CaptureRequest.CONTROL_ZOOM_RATIO, Float.valueOf(1.0f));
        map.put(CaptureRequest.SCALER_CROP_REGION, new Rect());
        map.put(CaptureRequest.CONTROL_AE_REGIONS, new MeteringRectangle[0]);
        map.put(CaptureRequest.CONTROL_AWB_REGIONS, new MeteringRectangle[0]);
        map.put(CaptureRequest.JPEG_QUALITY, (byte) 0);
        map.put(CaptureRequest.JPEG_ORIENTATION, 0);
        if (isAfAutoSupported(str)) {
            Log.e("AAAAA", "support AF: cameraid=" + str);
            map.put(CaptureRequest.CONTROL_AF_TRIGGER, 0);
            map.put(CaptureRequest.CONTROL_AF_MODE, 0);
            map.put(CaptureRequest.CONTROL_AF_REGIONS, new MeteringRectangle[0]);
        }
        return map;
    }

    private Map getSupportedCaptureResultKeys(String str) {
        HashMap map = new HashMap();
        map.put(CaptureResult.CONTROL_ZOOM_RATIO, Float.valueOf(1.0f));
        map.put(CaptureResult.SCALER_CROP_REGION, new Rect());
        map.put(CaptureResult.CONTROL_AE_REGIONS, new MeteringRectangle[0]);
        map.put(CaptureResult.CONTROL_AWB_REGIONS, new MeteringRectangle[0]);
        map.put(CaptureResult.JPEG_QUALITY, (byte) 0);
        map.put(CaptureResult.JPEG_ORIENTATION, 0);
        if (isAfAutoSupported(str)) {
            map.put(CaptureResult.CONTROL_AF_REGIONS, new MeteringRectangle[0]);
            map.put(CaptureResult.CONTROL_AF_TRIGGER, 0);
            map.put(CaptureResult.CONTROL_AF_MODE, 0);
            map.put(CaptureResult.CONTROL_AF_STATE, 0);
        }
        return map;
    }

    private boolean isAfAutoSupported(String str) {
        int[] iArr = (int[]) getCameraCharacteristics(str).get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (iArr == null) {
            return false;
        }
        for (int i : iArr) {
            if (i == 1) {
                return true;
            }
        }
        return false;
    }

    private static Map getCharacteristicsMap(Map map) {
        HashMap map2 = new HashMap();
        for (Map.Entry entry : map.entrySet()) {
            map2.put((String) entry.getKey(), new CameraCharacteristics((CameraMetadataNative) entry.getValue()));
        }
        return map2;
    }
}
