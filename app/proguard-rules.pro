# R8 rules for release builds.
# Keep the saved-data model untouched: these classes define the JSON file format on the phone.
# (kotlinx.serialization ships its own rules too; this is a cheap extra safety margin.)
-keep class com.cornetum.loopalarm.core.** { *; }
