// Compile-time stand-in; the Android XR system provides the real interface at runtime.
package com.android.extensions.xr.splitengine;

public interface MessageGroupCallback {
    void onMessageGroupComplete(int group);
}
