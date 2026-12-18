package com.android.oemextensions;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.ImageWriter;
import android.util.Log;
import android.view.Surface;
import androidx.camera.extensions.impl.service.CameraMetadataWrapper;
import androidx.camera.extensions.impl.service.CaptureStageImplWrapper;
import androidx.camera.extensions.impl.service.IPreviewExtenderImpl;
import androidx.camera.extensions.impl.service.IPreviewImageProcessorImpl;
import androidx.camera.extensions.impl.service.IProcessResultImpl;
import androidx.camera.extensions.impl.service.IRequestUpdateProcessorImpl;
import androidx.camera.extensions.impl.service.ImageWrapper;
import androidx.camera.extensions.impl.service.Size;
import androidx.camera.extensions.impl.service.TotalCaptureResultWrapper;
import java.util.List;

/* JADX INFO: loaded from: classes.dex */
public class PreviewExtenderImplStub extends IPreviewExtenderImpl.Stub {
    private CameraCharacteristics mCameraCharacteristics;
    private CaptureStageImplWrapper mCaptureStage;
    private final Context mContext;
    private final SimplePreviewImageProcessor mPreviewImageProcessor;
    private final int mProcessorType;
    private final SimpleRequestUpdateProcessor mRequestUpdateProcessor;

    public List getSupportedResolutions() {
        return null;
    }

    public boolean isExtensionAvailable(String str) {
        return false;
    }

    public void onInit(String str) {
    }

    public PreviewExtenderImplStub(Context context, int i) {
        this.mContext = context;
        if (i == 0 || i == 2) {
            this.mRequestUpdateProcessor = new SimpleRequestUpdateProcessor();
            this.mPreviewImageProcessor = null;
            this.mProcessorType = 0;
        } else if (i == 3 || i == 4) {
            this.mRequestUpdateProcessor = null;
            this.mPreviewImageProcessor = new SimplePreviewImageProcessor();
            this.mProcessorType = 1;
        } else {
            this.mRequestUpdateProcessor = null;
            this.mPreviewImageProcessor = null;
            this.mProcessorType = 2;
        }
    }

    class SimpleRequestUpdateProcessor extends IRequestUpdateProcessorImpl.Stub {
        private int mFrameCount;
        private Integer mWBMode;

        private SimpleRequestUpdateProcessor() {
            this.mFrameCount = 0;
            this.mWBMode = 1;
        }

        public CaptureStageImplWrapper process(TotalCaptureResultWrapper totalCaptureResultWrapper) {
            int i = this.mFrameCount + 1;
            this.mFrameCount = i;
            if (i % 90 != 0) {
                return null;
            }
            PreviewExtenderImplStub.this.mCaptureStage = new CaptureStageImplWrapper();
            PreviewExtenderImplStub.this.mCaptureStage.id = 0;
            int iIntValue = this.mWBMode.intValue();
            if (iIntValue == 1) {
                this.mWBMode = 8;
            } else if (iIntValue == 8) {
                this.mWBMode = 1;
            }
            PreviewExtenderImplStub.this.mCaptureStage.parameters = new CameraMetadataWrapper(PreviewExtenderImplStub.this.mCameraCharacteristics);
            PreviewExtenderImplStub.this.mCaptureStage.parameters.set(CaptureRequest.CONTROL_AWB_MODE, this.mWBMode);
            this.mFrameCount = 0;
            return PreviewExtenderImplStub.this.mCaptureStage;
        }
    }

    class SimplePreviewImageProcessor extends IPreviewImageProcessorImpl.Stub {
        private ImageWriter mWriter;

        public void onImageFormatUpdate(int i) {
        }

        public void onResolutionUpdate(Size size) {
        }

        private SimplePreviewImageProcessor() {
        }

        public void close() {
            ImageWriter imageWriter = this.mWriter;
            if (imageWriter != null) {
                imageWriter.close();
            }
        }

        public void onOutputSurface(Surface surface, int i) {
            this.mWriter = ImageWriter.newInstance(surface, i);
        }

        public void process(ImageWrapper imageWrapper, TotalCaptureResultWrapper totalCaptureResultWrapper, IProcessResultImpl iProcessResultImpl) {
            this.mWriter.queueInputImage(imageWrapper.get());
            imageWrapper.decrement();
        }
    }

    public void onDeInit() {
        SimplePreviewImageProcessor simplePreviewImageProcessor = this.mPreviewImageProcessor;
        if (simplePreviewImageProcessor != null) {
            simplePreviewImageProcessor.close();
        }
    }

    public CaptureStageImplWrapper onPresetSession() {
        CaptureStageImplWrapper captureStageImplWrapper = new CaptureStageImplWrapper();
        captureStageImplWrapper.id = 101;
        CameraMetadataWrapper cameraMetadataWrapper = new CameraMetadataWrapper(this.mCameraCharacteristics);
        captureStageImplWrapper.parameters = cameraMetadataWrapper;
        cameraMetadataWrapper.set(CaptureRequest.CONTROL_AWB_MODE, 8);
        return captureStageImplWrapper;
    }

    public CaptureStageImplWrapper onEnableSession() {
        CaptureStageImplWrapper captureStageImplWrapper = new CaptureStageImplWrapper();
        captureStageImplWrapper.id = 101;
        CameraMetadataWrapper cameraMetadataWrapper = new CameraMetadataWrapper(this.mCameraCharacteristics);
        captureStageImplWrapper.parameters = cameraMetadataWrapper;
        cameraMetadataWrapper.set(CaptureRequest.CONTROL_AWB_MODE, 8);
        return captureStageImplWrapper;
    }

    public CaptureStageImplWrapper onDisableSession() {
        CaptureStageImplWrapper captureStageImplWrapper = new CaptureStageImplWrapper();
        captureStageImplWrapper.id = 101;
        CameraMetadataWrapper cameraMetadataWrapper = new CameraMetadataWrapper(this.mCameraCharacteristics);
        captureStageImplWrapper.parameters = cameraMetadataWrapper;
        cameraMetadataWrapper.set(CaptureRequest.CONTROL_AWB_MODE, 8);
        return captureStageImplWrapper;
    }

    public void init(String str) {
        try {
            this.mCameraCharacteristics = ((CameraManager) this.mContext.getSystemService(CameraManager.class)).getCameraCharacteristics(str);
        } catch (CameraAccessException e) {
            Log.e("PreviewExtenderImplStub", "Cannot get CameraCharacteristics", e);
        }
        CaptureStageImplWrapper captureStageImplWrapper = new CaptureStageImplWrapper();
        this.mCaptureStage = captureStageImplWrapper;
        captureStageImplWrapper.id = 0;
        captureStageImplWrapper.parameters = new CameraMetadataWrapper(this.mCameraCharacteristics);
        this.mCaptureStage.parameters.set(CaptureRequest.CONTROL_AWB_MODE, 1);
    }

    public CaptureStageImplWrapper getCaptureStage() {
        return this.mCaptureStage;
    }

    public int getProcessorType() {
        return this.mProcessorType;
    }

    public IPreviewImageProcessorImpl getPreviewImageProcessor() {
        return this.mPreviewImageProcessor;
    }

    public IRequestUpdateProcessorImpl getRequestUpdateProcessor() {
        return this.mRequestUpdateProcessor;
    }
}
