// Compile-time stand-in; the Android XR system provides the real interface at runtime.
package com.android.extensions.xr.splitengine;

public interface RequestCallback {
    void onResult(byte[] result);
}
