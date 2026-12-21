# The app is open source: keep names, so crash reports stay readable without a mapping file.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# jsoup's compile-only nullness annotations are not on the runtime classpath.
-dontwarn org.jspecify.annotations.**
