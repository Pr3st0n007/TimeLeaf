# TimeLeaf app-specific ProGuard/R8 rules.
# Keep this file even when empty to satisfy release minify configuration.

# Glance action callbacks are instantiated via reflection from click actions.
# Keep callback classes and members so release builds keep widget taps working.
-keep class com.timeleaf.ui.widgets.** implements androidx.glance.appwidget.action.ActionCallback { *; }

# Retrofit + Gson use Kotlin data-class field names for JSON payloads.
# Keep the network DTOs intact so release minification does not rename request/response fields.
-keep class com.timeleaf.data.network.** { *; }
