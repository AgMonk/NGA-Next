# 保留 jsoup（反射选取器）、Retrofit、OkHttp 的平台签名
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
-keepattributes Signature, InnerClasses, *Annotation*
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**

# 数据模型走 kotlinx.serialization，不靠反射；Room 生成的实现类由 AGP 规则处理
-keepclassmembers class com.nga.next.** {
    *** Companion;
}

# API 模块（includeBuild 的 plain jar，META-INF 规则不会被 AGP 自动消费）：
# @Serializable 模型与枚举的 Companion/serializer 必须保留，否则运行时
# Json.decodeFromString 找不到编译期生成的 serializer 直接崩（§10 构建节）。
-keepclassmembers class com.nga.webapi.** {
    *** Companion;
}
-keepclasseswithmembers class com.nga.webapi.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.nga.webapi.**$$serializer { *; }

# BBCode 解析库：AST 数据类无反射，Companion/serializer 同理保一次
-keepclassmembers class com.nga.bbscode.** {
    *** Companion;
}
-keep,includedescriptorclasses class com.nga.bbscode.**$$serializer { *; }

# 注：当前导航是 HomeScreen 内的 sealed interface 状态切换（无 @Serializable 路由键），
# 未来若切到 navigation3 的 @Serializable NavKey，需补 routes 包的 serializer keep 规则。
