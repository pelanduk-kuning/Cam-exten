package com.android.oemextensions;

import androidx.camera.extensions.impl.service.CaptureFailureWrapper;
import androidx.camera.extensions.impl.service.CaptureResultWrapper;
import androidx.camera.extensions.impl.service.IRequestCallback;
import androidx.camera.extensions.impl.service.TotalCaptureResultWrapper;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitRequestProcessorImpl;
import java.util.HashMap;

/* JADX INFO: loaded from: classes.dex */
class IRequestCallbackStubImpl extends IRequestCallback.Stub {
    HashMap mRequestHashMap;
    private UnitRequestProcessorImpl.Callback mUnitCallBack;

    IRequestCallbackStubImpl(UnitRequestProcessorImpl.Callback callback, HashMap map) {
        this.mUnitCallBack = callback;
        this.mRequestHashMap = map;
    }

    public void onCaptureStarted(int i, long j, long j2) {
        this.mUnitCallBack.onCaptureStarted((UnitRequestProcessorImpl.Request) this.mRequestHashMap.get(Integer.valueOf(i)), j, j2);
    }

    public void onCaptureProgressed(int i, CaptureResultWrapper captureResultWrapper) {
        this.mUnitCallBack.onCaptureProgressed((UnitRequestProcessorImpl.Request) this.mRequestHashMap.get(Integer.valueOf(i)), captureResultWrapper.toCaptureResult());
    }

    public void onCaptureCompleted(int i, TotalCaptureResultWrapper totalCaptureResultWrapper) {
        this.mUnitCallBack.onCaptureCompleted((UnitRequestProcessorImpl.Request) this.mRequestHashMap.get(Integer.valueOf(i)), totalCaptureResultWrapper.toTotalCaptureResult());
    }

    public void onCaptureFailed(int i, CaptureFailureWrapper captureFailureWrapper) {
        this.mUnitCallBack.onCaptureFailed((UnitRequestProcessorImpl.Request) this.mRequestHashMap.get(Integer.valueOf(i)), captureFailureWrapper.toCaptureFailure());
    }

    public void onCaptureBufferLost(int i, long j, int i2) {
        this.mUnitCallBack.onCaptureBufferLost((UnitRequestProcessorImpl.Request) this.mRequestHashMap.get(Integer.valueOf(i)), j, i2);
    }

    public void onCaptureSequenceCompleted(int i, long j) {
        this.mUnitCallBack.onCaptureSequenceCompleted(i, j);
    }

    public void onCaptureSequenceAborted(int i) {
        this.mUnitCallBack.onCaptureSequenceAborted(i);
    }
}
