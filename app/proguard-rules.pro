# OpenCV gọi qua JNI: không được đổi tên hoặc xoá
-keep class org.opencv.** { *; }
-dontwarn org.opencv.**

# Giữ số dòng để đọc được stack trace khi crash
-keepattributes SourceFile,LineNumberTable
