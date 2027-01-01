# JNI native methods in Nano must keep exact class and method names for libnano.so.
-keep class jp.tenari.flick.Nano {
    native <methods>;
}
