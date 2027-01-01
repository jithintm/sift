# R8 traces what Sift uses. PDFBox creates its security handlers by reflection, so keep their constructors.
-keepclassmembers class com.tom_roush.pdfbox.pdmodel.encryption.*SecurityHandler { <init>(...); }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
