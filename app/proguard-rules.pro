# Release shrinker rules. The libraries (OkHttp, Media3, Navigation, Compose, security-crypto) bring their own.

# Enum values are stored by name (preferences, backups, saved workflows, burst projects, H3 drafts): keep the names as
# written, whatever R8 makes of the classes around them.
-keepclassmembers enum sh.hnet.comfychair.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Stack traces in error details stay readable enough to report
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep the coroutine flow limit helpers stable across R8 runs (same rule as the family's apps)
-keep class kotlinx.coroutines.flow.FlowKt__LimitKt {
    *** *emitAbort*(...);
}

# The debug log names exceptions and generation events by their class (no messages, which may quote user data)
-keepnames class * extends java.lang.Throwable
-keepnames class sh.hnet.comfychair.viewmodel.GenerationEvent
-keepnames class sh.hnet.comfychair.viewmodel.GenerationEvent$*
