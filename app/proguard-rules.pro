# Le SDK Glyph est appelé par réflexion : on le conserve tel quel.
-keep class com.nothing.** { *; }
-dontwarn com.nothing.**

# youtubedl-android (Jackson + réflexion)
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keepattributes *Annotation*, Signature, InnerClasses
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.compress.**
-dontwarn java.beans.**
-dontwarn org.w3c.dom.bootstrap.**
