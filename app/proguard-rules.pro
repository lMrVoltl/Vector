-keep class com.voltage.vector.data.** { *; }
-keep class com.voltage.vector.service.** { *; }
-keep class com.voltage.vector.service.TProxyService { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
