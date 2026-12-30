# Keep Kotlinx Serialization generated classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

# Keep GeckoView, Termux TerminalView, and PDN Engine classes
-keep class org.mozilla.geckoview.** { *; }
-keep class com.termux.terminal.** { *; }
-keep class com.termux.view.** { *; }
-keep class id.or.oo.pr.engine.** { *; }
