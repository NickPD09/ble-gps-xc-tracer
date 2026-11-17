# R8-Regeln für den Release-(Teilen-)Build.
# Die App selbst nutzt keine Reflection. MapLibre, Play-Dienste, OkHttp und Coroutines bringen eigene Regeln mit
# (consumer rules); von nativem Code genutzte MapLibre-Klassen sind dort per @Keep geschützt.
# Stack-Traces aus Absturzmeldungen bleiben mit app/build/outputs/mapping/release/mapping.txt lesbar.
-keepattributes SourceFile,LineNumberTable
