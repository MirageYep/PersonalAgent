# Project-specific R8 rules. Library rules (Hilt, Room, Ktor, kotlinx.serialization, Tink) ship as consumer rules.

# Guava, which camera-compose 1.7.0 brings, names an annotation that is only needed to translate it to Objective-C.
# Can go with CameraX 1.8 (PLAN §9.4.24).
-dontwarn com.google.j2objc.annotations.**
