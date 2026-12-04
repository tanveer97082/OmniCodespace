package com.omnicodespace.ide.data.build

enum class BuildTargetType(
    val title: String,
    val badge: String
) {
    ANDROID_APK_DEBUG("Android APK (Debug)", "APK"),
    ANDROID_APK_RELEASE("Android APK (Release)", "APK"),
    WEB_STATIC_BUNDLE("Web Static Bundle", "WEB"),
    LINUX_ARM64_BINARY("Linux ARM64 Binary", "ARM64"),
    PYTHON_WHEEL_PACKAGE("Python Wheel Package", "PY")
}
