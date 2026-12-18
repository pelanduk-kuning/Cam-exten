package com.android.oemextensions;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.impl.CameraMetadataNative;
import android.os.RemoteException;
import android.util.Log;
import android.util.Size;
import android.view.Surface;
import androidx.camera.extensions.impl.service.CameraMetadataWrapper;
import androidx.camera.extensions.impl.service.CameraOutputConfig;
import androidx.camera.extensions.impl.service.CameraSessionConfig;
import androidx.camera.extensions.impl.service.ICaptureCallback;
import androidx.camera.extensions.impl.service.IRequestProcessorImpl;
import androidx.camera.extensions.impl.service.ISessionProcessorImpl;
import androidx.camera.extensions.impl.service.OutputSurface;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitCamera2SessionConfigImpl;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitOutputSurfaceImpl;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitSessionProcessorImpl;
import com.oplus.ocs.camera.extensions.unitinterface.advanced.UnitSurfaceOutputConfigImpl;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/* JADX INFO: loaded from: classes.dex */
public class SessionProcessorStubImpl extends ISessionProcessorImpl.Stub {
    private CameraCharacteristics mCameraCharacteristics;
    private Context mContext;
    private UnitSessionProcessorImpl mUnitSessionProcessor;
    private String mCameraId = null;
    private long mVendorId = 0L;

    public SessionProcessorStubImpl(Context context, CameraCharacteristics cameraCharacteristics, UnitSessionProcessorImpl unitSessionProcessorImpl) {
        this.mContext = context;
        this.mUnitSessionProcessor = unitSessionProcessorImpl;
        this.mCameraCharacteristics = cameraCharacteristics;
    }

    public CameraSessionConfig initSession(String str, Map map, OutputSurface outputSurface, OutputSurface outputSurface2, OutputSurface outputSurface3) {
        ArrayList arrayList = new ArrayList();
        this.mCameraId = str;
        UnitCamera2SessionConfigImpl unitCamera2SessionConfigImplInitSession = this.mUnitSessionProcessor.initSession(str, getCharacteristicsMap(map), this.mContext, createUnitOutputSurfaceImpl(outputSurface), createUnitOutputSurfaceImpl(outputSurface2), createUnitOutputSurfaceImpl(outputSurface3));
        for (UnitSurfaceOutputConfigImpl unitSurfaceOutputConfigImpl : unitCamera2SessionConfigImplInitSession.getOutputConfigs()) {
            CameraOutputConfig cameraOutputConfig = new CameraOutputConfig();
            cameraOutputConfig.outputId = unitSurfaceOutputConfigImpl.getId();
            cameraOutputConfig.type = 0;
            cameraOutputConfig.surface = unitSurfaceOutputConfigImpl.getSurface();
            cameraOutputConfig.physicalCameraId = unitSurfaceOutputConfigImpl.getPhysicalCameraId();
            arrayList.add(cameraOutputConfig);
        }
        this.mVendorId = VendorUtil.getVendorId(this.mCameraCharacteristics, Integer.parseInt(this.mCameraId));
        CameraSessionConfig cameraSessionConfig = new CameraSessionConfig();
        cameraSessionConfig.sessionTemplateId = unitCamera2SessionConfigImplInitSession.getSessionTemplateId();
        cameraSessionConfig.outputConfigs = arrayList;
        cameraSessionConfig.sessionParameter = new CameraMetadataWrapper(this.mVendorId);
        for (Map.Entry entry : unitCamera2SessionConfigImplInitSession.getSessionParameters().entrySet()) {
            try {
                cameraSessionConfig.sessionParameter.set((CaptureRequest.Key) entry.getKey(), entry.getValue());
            } catch (Exception e) {
                Log.d("SessionProcessorStubImpl", "initSession  " + e);
            }
        }
        return cameraSessionConfig;
    }

    private UnitOutputSurfaceImpl createUnitOutputSurfaceImpl(final OutputSurface outputSurface) {
        if (outputSurface == null) {
            return null;
        }
        return new UnitOutputSurfaceImpl() { // from class: com.android.oemextensions.SessionProcessorStubImpl.1
            public Surface getSurface() {
                return outputSurface.surface;
            }

            public Size getSize() {
                androidx.camera.extensions.impl.service.Size size = outputSurface.size;
                return new Size(size.width, size.height);
            }

            public int getImageFormat() {
                return outputSurface.imageFormat;
            }
        };
    }

    public void deInitSession() {
        this.mUnitSessionProcessor.deInitSession();
    }

    public void onCaptureSessionStart(IRequestProcessorImpl iRequestProcessorImpl) {
        this.mUnitSessionProcessor.onCaptureSessionStart(new UnitRequestProcessorImplAdapter(iRequestProcessorImpl, this.mVendorId));
    }

    public void onCaptureSessionEnd() {
        this.mUnitSessionProcessor.onCaptureSessionEnd();
    }

    public void setParameters(CaptureRequest captureRequest) {
        HashMap map = new HashMap();
        for (CaptureRequest.Key<?> key : captureRequest.getKeys()) {
            map.put(key, captureRequest.get(key));
        }
        this.mUnitSessionProcessor.setParameters(map);
    }

    public int startTrigger(CaptureRequest captureRequest, ICaptureCallback iCaptureCallback) {
        HashMap map = new HashMap();
        for (CaptureRequest.Key<?> key : captureRequest.getKeys()) {
            map.put(key, captureRequest.get(key));
        }
        return this.mUnitSessionProcessor.startTrigger(map, getUnitCaptureCallback(iCaptureCallback));
    }

    public int startRepeating(ICaptureCallback iCaptureCallback) {
        return this.mUnitSessionProcessor.startRepeating(getUnitCaptureCallback(iCaptureCallback));
    }

    public void stopRepeating() {
        this.mUnitSessionProcessor.stopRepeating();
    }

    public int startCapture(ICaptureCallback iCaptureCallback) {
        return this.mUnitSessionProcessor.startCapture(getUnitCaptureCallback(iCaptureCallback));
    }

    public void abortCapture(int i) {
        this.mUnitSessionProcessor.abortCapture(i);
    }

    private UnitSessionProcessorImpl.CaptureCallback getUnitCaptureCallback(final ICaptureCallback iCaptureCallback) {
        return new UnitSessionProcessorImpl.CaptureCallback() { // from class: com.android.oemextensions.SessionProcessorStubImpl.2
            public void onCaptureProcessProgressed(int i) {
            }

            public void onCaptureStarted(int i, long j) {
                try {
                    ICaptureCallback iCaptureCallback2 = iCaptureCallback;
                    if (iCaptureCallback2 != null) {
                        iCaptureCallback2.onCaptureStarted(i, j);
                    }
                } catch (RemoteException e) {
                    e.printStackTrace();
                }
            }

            public void onCaptureProcessStarted(int i) {
                try {
                    ICaptureCallback iCaptureCallback2 = iCaptureCallback;
                    if (iCaptureCallback2 != null) {
                        iCaptureCallback2.onCaptureProcessStarted(i);
                    }
                } catch (RemoteException e) {
                    e.printStackTrace();
                }
            }

            public void onCaptureFailed(int i) {
                try {
                    ICaptureCallback iCaptureCallback2 = iCaptureCallback;
                    if (iCaptureCallback2 != null) {
                        iCaptureCallback2.onCaptureFailed(i);
                    }
                } catch (RemoteException e) {
                    e.printStackTrace();
                }
            }

            public void onCaptureSequenceCompleted(int i) {
                try {
                    ICaptureCallback iCaptureCallback2 = iCaptureCallback;
                    if (iCaptureCallback2 != null) {
                        iCaptureCallback2.onCaptureSequenceCompleted(i);
                    }
                } catch (RemoteException e) {
                    e.printStackTrace();
                }
            }

            public void onCaptureSequenceAborted(int i) {
                try {
                    ICaptureCallback iCaptureCallback2 = iCaptureCallback;
                    if (iCaptureCallback2 != null) {
                        iCaptureCallback2.onCaptureSequenceAborted(i);
                    }
                } catch (RemoteException e) {
                    e.printStackTrace();
                }
            }

            public void onCaptureCompleted(long j, int i, Map map) {
                try {
                    if (iCaptureCallback == null) {
                        return;
                    }
                    CameraMetadataWrapper cameraMetadataWrapper = new CameraMetadataWrapper(SessionProcessorStubImpl.this.mVendorId);
                    for (Map.Entry entry : map.entrySet()) {
                        try {
                            cameraMetadataWrapper.set((CaptureResult.Key) entry.getKey(), entry.getValue());
                        } catch (Exception unused) {
                        }
                    }
                    iCaptureCallback.onCaptureCompleted(j, i, cameraMetadataWrapper);
                } catch (RemoteException e) {
                    e.printStackTrace();
                }
            }
        };
    }

    private static Map getCharacteristicsMap(Map map) {
        HashMap map2 = new HashMap();
        for (Map.Entry entry : map.entrySet()) {
            map2.put((String) entry.getKey(), new CameraCharacteristics((CameraMetadataNative) entry.getValue()));
        }
        return map2;
    }
}
