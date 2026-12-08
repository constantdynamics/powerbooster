# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class nl.constantdynamics.powerbooster.**$$serializer { *; }
-keepclassmembers class nl.constantdynamics.powerbooster.** { *** Companion; }
-keepclasseswithmembers class nl.constantdynamics.powerbooster.** { kotlinx.serialization.KSerializer serializer(...); }
# The exercise library is read as a resource of the planner module.
-keepdirectories exercises
# Widget buttons are created by class name.
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
