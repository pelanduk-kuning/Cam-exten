package com.android.oemextensions;

import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.os.RemoteException;
import android.util.Log;
import androidx.camera.extensions.impl.service.CameraMetadataWrapper;
import androidx.camera.extensions.impl.service.IImageProcessorImpl;
import androidx.camera.extensions.impl.service.IRequestProcessorImpl;
import androidx.camera.extensions.impl.service.ImageWrapper;
import androidx.camera.extensions.impl.service.Request;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitImageProcessorImpl;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitImageReferenceImpl;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitRequestProcessorImpl;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/* JADX INFO: loaded from: classes.dex */
class UnitRequestProcessorImplAdapter implements UnitRequestProcessorImpl {
    private int mRequestIdIndex = 0;
    private IRequestProcessorImpl mRequestProcessor;
    private long mVendorId;

    UnitRequestProcessorImplAdapter(IRequestProcessorImpl iRequestProcessorImpl, long j) {
        this.mRequestProcessor = iRequestProcessorImpl;
        this.mVendorId = j;
    }

    public void setImageProcessor(int i, final UnitImageProcessorImpl unitImageProcessorImpl) {
        try {
            this.mRequestProcessor.setImageProcessor(i, new IImageProcessorImpl.Stub() { // from class: com.android.oemextensions.UnitRequestProcessorImplAdapter.1
                public void onNextImageAvailable(int i2, final ImageWrapper imageWrapper, String str) {
                    unitImageProcessorImpl.onNextImageAvailable(i2, imageWrapper.get().getTimestamp(), new UnitImageReferenceImpl() { // from class: com.android.oemextensions.UnitRequestProcessorImplAdapter.1.1
                        public boolean increment() {
                            return imageWrapper.increment();
                        }

                        public boolean decrement() {
                            return imageWrapper.decrement();
                        }

                        public Image get() {
                            return imageWrapper.get();
                        }
                    }, str);
                }
            });
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public int submit(UnitRequestProcessorImpl.Request request, UnitRequestProcessorImpl.Callback callback) {
        try {
            Log.w("UnitRequestProcessorImplAdapter", "submit");
            Request request2 = getRequest(request);
            HashMap map = new HashMap();
            map.put(Integer.valueOf(request2.requestId), request);
            return this.mRequestProcessor.submit(request2, new IRequestCallbackStubImpl(callback, map));
        } catch (RemoteException e) {
            e.printStackTrace();
            return -1;
        }
    }

    public int submit(List list, UnitRequestProcessorImpl.Callback callback) {
        Log.w("UnitRequestProcessorImplAdapter", "submits");
        ArrayList arrayList = new ArrayList();
        HashMap map = new HashMap();
        Iterator it = list.iterator();
        while (it.hasNext()) {
            UnitRequestProcessorImpl.Request request = (UnitRequestProcessorImpl.Request) it.next();
            Request request2 = getRequest(request);
            arrayList.add(request2);
            map.put(Integer.valueOf(request2.requestId), request);
        }
        try {
            return this.mRequestProcessor.submitBurst(arrayList, new IRequestCallbackStubImpl(callback, map));
        } catch (RemoteException e) {
            e.printStackTrace();
            return -1;
        }
    }

    public int setRepeating(UnitRequestProcessorImpl.Request request, UnitRequestProcessorImpl.Callback callback) {
        try {
            Log.w("UnitRequestProcessorImplAdapter", "setRepeating");
            Request request2 = getRequest(request);
            HashMap map = new HashMap();
            map.put(Integer.valueOf(request2.requestId), request);
            return this.mRequestProcessor.setRepeating(request2, new IRequestCallbackStubImpl(callback, map));
        } catch (RemoteException | IllegalStateException e) {
            e.printStackTrace();
            return -1;
        }
    }

    public void abortCaptures() {
        try {
            this.mRequestProcessor.abortCaptures();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    public void stopRepeating() {
        try {
            this.mRequestProcessor.stopRepeating();
        } catch (RemoteException e) {
            e.printStackTrace();
        }
    }

    private Request getRequest(UnitRequestProcessorImpl.Request request) {
        Request request2 = new Request();
        request2.templateId = request.getTemplateId().intValue();
        request2.targetOutputConfigIds = new int[request.getTargetOutputConfigIds().size()];
        for (int i = 0; i < request.getTargetOutputConfigIds().size(); i++) {
            request2.targetOutputConfigIds[i] = ((Integer) request.getTargetOutputConfigIds().get(i)).intValue();
        }
        int i2 = this.mRequestIdIndex;
        this.mRequestIdIndex = i2 + 1;
        request2.requestId = i2;
        request2.parameters = new CameraMetadataWrapper(this.mVendorId);
        for (Map.Entry entry : request.getParameters().entrySet()) {
            try {
                request2.parameters.set((CaptureRequest.Key) entry.getKey(), entry.getValue());
            } catch (Exception unused) {
            }
        }
        return request2;
    }
}
