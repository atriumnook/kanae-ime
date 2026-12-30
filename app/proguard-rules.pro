# 縮めるのは、使わないコードを除き、残りを速くするため。名前は変えない(クラッシュログの場所の名前を読めるように)。
# ファイル名と行番号は R8 が書き換える。元に戻すには、同じビルドの build/outputs/mapping/release/mapping.txt が要る
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# JNA は、ネイティブの側とリフレクションから、クラス、フィールド、メソッドを名前で探す
-keep class com.sun.jna.** { *; }
-keep class app.kanae.bridge.ffi.** { *; }
# JNA の PC 向けの部分だけが使う
-dontwarn java.awt.**
