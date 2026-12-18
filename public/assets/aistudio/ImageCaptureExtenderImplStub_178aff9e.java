package com.android.oemextensions;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.media.Image;
import android.media.ImageWriter;
import android.os.RemoteException;
import android.util.Log;
import android.view.Surface;
import androidx.camera.extensions.impl.service.CameraMetadataWrapper;
import androidx.camera.extensions.impl.service.CaptureBundle;
import androidx.camera.extensions.impl.service.CaptureStageImplWrapper;
import androidx.camera.extensions.impl.service.ICaptureProcessorImpl;
import androidx.camera.extensions.impl.service.IImageCaptureExtenderImpl;
import androidx.camera.extensions.impl.service.IProcessResultImpl;
import androidx.camera.extensions.impl.service.LatencyRange;
import androidx.camera.extensions.impl.service.Size;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

/* JADX INFO: loaded from: classes.dex */
public class ImageCaptureExtenderImplStub extends IImageCaptureExtenderImpl.Stub {
    private CameraCharacteristics mCameraCharacteristics;
    private final Context mContext;
    private final List mResultKeyList = Arrays.asList(CaptureResult.CONTROL_AE_MODE, CaptureResult.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureResult.CONTROL_AE_LOCK, CaptureResult.CONTROL_AE_STATE, CaptureResult.FLASH_MODE, CaptureResult.FLASH_STATE, CaptureResult.JPEG_QUALITY, CaptureResult.JPEG_ORIENTATION);
    ICaptureProcessorImpl mCaptureProcessor = new ICaptureProcessorImpl.Stub() { // from class: com.android.oemextensions.ImageCaptureExtenderImplStub.1
        private ImageWriter mImageWriter;

        public void onImageFormatUpdate(int i) {
        }

        public void onResolutionUpdate(Size size) {
        }

        public void onOutputSurface(Surface surface, int i) {
            this.mImageWriter = ImageWriter.newInstance(surface, 1);
        }

        public void process(List list, IProcessResultImpl iProcessResultImpl) {
            CaptureBundle captureBundle = (CaptureBundle) list.get(0);
            TotalCaptureResult totalCaptureResult = captureBundle.captureResult.toTotalCaptureResult();
            if (iProcessResultImpl != null) {
                CameraMetadataWrapper cameraMetadataWrapper = new CameraMetadataWrapper(ImageCaptureExtenderImplStub.this.mCameraCharacteristics);
                Long l = (Long) totalCaptureResult.get(CaptureResult.SENSOR_TIMESTAMP);
                if (l != null) {
                    for (CaptureResult.Key key : ImageCaptureExtenderImplStub.this.mResultKeyList) {
                        if (totalCaptureResult.get(key) != null) {
                            cameraMetadataWrapper.set(key, totalCaptureResult.get(key));
                        }
                    }
                    try {
                        iProcessResultImpl.onCaptureCompleted(l.longValue(), cameraMetadataWrapper);
                    } catch (RemoteException unused) {
                    }
                }
            }
            Image imageDequeueInputImage = this.mImageWriter.dequeueInputImage();
            ByteBuffer buffer = imageDequeueInputImage.getPlanes()[0].getBuffer();
            ByteBuffer buffer2 = imageDequeueInputImage.getPlanes()[2].getBuffer();
            ByteBuffer buffer3 = imageDequeueInputImage.getPlanes()[1].getBuffer();
            Image image = captureBundle.captureImage.get();
            buffer.put(image.getPlanes()[0].getBuffer());
            buffer2.put(image.getPlanes()[2].getBuffer());
            buffer3.put(image.getPlanes()[1].getBuffer());
            Long l2 = (Long) totalCaptureResult.get(CaptureResult.SENSOR_TIMESTAMP);
            if (l2 != null) {
                imageDequeueInputImage.setTimestamp(l2.longValue());
            } else {
                Log.e("ImageCaptureExtenderImplStub", "Sensor timestamp absent using default!");
            }
            this.mImageWriter.queueInputImage(imageDequeueInputImage);
            Iterator it = list.iterator();
            while (it.hasNext()) {
                ((CaptureBundle) it.next()).captureImage.decrement();
            }
        }
    };

    public CameraMetadataWrapper getAvailableCaptureRequestKeys() {
        return null;
    }

    public CameraMetadataWrapper getAvailableCaptureResultKeys() {
        return null;
    }

    public LatencyRange getEstimatedCaptureLatencyRange(Size size) {
        return null;
    }

    public int getMaxCaptureStage() {
        return 1;
    }

    public List getSupportedResolutions() {
        return null;
    }

    public boolean isExtensionAvailable(String str) {
        return false;
    }

    public void onDeInit() {
    }

    public CaptureStageImplWrapper onDisableSession() {
        return null;
    }

    public CaptureStageImplWrapper onEnableSession() {
        return null;
    }

    public void onInit(String str) {
    }

    public CaptureStageImplWrapper onPresetSession() {
        return null;
    }

    public ImageCaptureExtenderImplStub(Context context, int i) {
        this.mContext = context;
    }

    public void init(String str) {
        try {
            this.mCameraCharacteristics = ((CameraManager) this.mContext.getSystemService(CameraManager.class)).getCameraCharacteristics(str);
        } catch (CameraAccessException e) {
            Log.e("ImageCaptureExtenderImplStub", "Cannot get CameraCharacteristics", e);
        }
    }

    public ICaptureProcessorImpl getCaptureProcessor() {
        return this.mCaptureProcessor;
    }

    public List getCaptureStages() {
        CaptureStageImplWrapper captureStageImplWrapper = new CaptureStageImplWrapper();
        captureStageImplWrapper.id = 0;
        captureStageImplWrapper.parameters = new CameraMetadataWrapper(this.mCameraCharacteristics);
        return Arrays.asList(captureStageImplWrapper);
    }
}
