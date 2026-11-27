// Compile-time stand-in for an interface that Android XR devices provide at runtime. It is a
// compileOnly dependency and is never packaged; R8 needs it to keep lambdas that implement it.
package com.android.extensions.xr.function;

public interface Consumer<T> {
    void accept(T value);
}
