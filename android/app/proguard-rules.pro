# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# ── 눈길 ──
# 릴리스 빌드에서 코드 줄이기(R8)가 지우거나 이름을 바꾸면 안 되는 것들.
# 아직 릴리스 빌드로 실기기에서 확인하지는 못했다: 릴리스로 만들었는데 무언가 안 되면 여기부터 본다.

# 앱 코드는 통째로 둔다: Capacitor가 플러그인 메서드를 이름으로 부르고(@PluginMethod),
# JNI(lc3_jni.c)가 클래스·메서드 이름으로 찾으며, 매니페스트가 서비스·리시버를 이름으로 가리킨다.
-keep class com.cortana.nungil.** { *; }

# 폰 안 음성인식(sherpa-onnx): 네이티브 코드가 Kotlin 클래스의 필드를 이름으로 읽는다
-keep class com.k2fsa.sherpa.onnx.** { *; }

# 네이티브 메서드를 가진 클래스 이름
-keepclasseswithmembernames class * { native <methods>; }

# 애너테이션·제네릭 정보(Capacitor, Kotlin)
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# 죽었을 때 남기는 기록(로그의 스택)에서 줄 번호를 볼 수 있게
-keepattributes SourceFile, LineNumberTable
